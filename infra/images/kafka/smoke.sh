# 포맷 · 기동 · 압축 방식마다 메시지 한 건 주고받기
set -eu
export LOG_DIR=/tmp EXTRA_ARGS="-name kafkaServer" KAFKA_HEAP_OPTS=-Xmx384m
export KAFKA_LOG4J_OPTS=-Dlog4j2.configurationFile=/etc/kafka/docker/log4j2.yaml
cat > /tmp/server.properties <<CONF
process.roles=broker,controller
node.id=1
controller.quorum.voters=1@127.0.0.1:9093
controller.listener.names=CONTROLLER
inter.broker.listener.name=INTERNAL
listeners=INTERNAL://127.0.0.1:9092,CONTROLLER://127.0.0.1:9093
listener.security.protocol.map=INTERNAL:PLAINTEXT,CONTROLLER:PLAINTEXT
log.dirs=/tmp/data
offsets.topic.replication.factor=1
CONF
cd /opt/kafka/bin
./kafka-storage.sh format --cluster-id "$(./kafka-storage.sh random-uuid)" --config /tmp/server.properties > /dev/null
./kafka-server-start.sh /tmp/server.properties > /tmp/server.log 2>&1 &
n=0
until grep -q 'Kafka Server started' /tmp/server.log; do
  n=$((n + 1))
  [ "$n" -lt 60 ] || { tail -20 /tmp/server.log; exit 1; }
  sleep 1
done
export KAFKA_HEAP_OPTS=-Xmx128m
unset KAFKA_LOG4J_OPTS
for codec in gzip snappy lz4 zstd; do
  echo "hello $codec" | ./kafka-console-producer.sh --bootstrap-server 127.0.0.1:9092 --topic "t-$codec" --compression-codec "$codec" 2> /dev/null || true
  got=$(./kafka-console-consumer.sh --bootstrap-server 127.0.0.1:9092 --topic "t-$codec" --from-beginning --max-messages 1 --timeout-ms 20000 2> /dev/null || true)
  [ "$got" = "hello $codec" ] || { echo "$codec 메시지를 못 읽음"; exit 1; }
  echo "ok $codec"
done
