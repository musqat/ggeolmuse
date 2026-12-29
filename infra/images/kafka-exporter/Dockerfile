# 공식 이미지의 실행 파일을 같은 버전 소스와 고친 Go · 라이브러리로 다시 빌드해 바꿈
FROM golang:1.27.5-alpine3.25@sha256:8a75a689dd0c842764e6df05ff6d8a06fd2c2824f3668352f747bef28e6b39fa AS build
# 아래 공식 이미지의 태그
ARG VERSION
# 날짜가 바뀌면 아래 레이어를 다시 만듦
ARG PATCH_DATE
WORKDIR /build
RUN go mod init build && go get "github.com/danielqsj/kafka_exporter@$VERSION" \
  golang.org/x/net@latest github.com/klauspost/compress@latest
RUN CGO_ENABLED=0 go build -trimpath -ldflags "-s -w -X github.com/prometheus/common/version.Version=${VERSION#v}" \
  github.com/danielqsj/kafka_exporter

FROM danielqsj/kafka-exporter:v1.12.0@sha256:c3e9a1ee6bdaea3f912e59d6faf2acde71264fa6182823bdd4626dd67fbc3451
COPY --from=build /build/kafka_exporter /bin/kafka_exporter
