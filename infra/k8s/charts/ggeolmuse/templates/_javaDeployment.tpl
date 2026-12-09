{{/*
자바 서비스 Deployment 의 공통 앞부분, env 항목 직전까지
인자: svc · Values · Chart
*/}}
{{- define "ggeolmuse.javaPodHeader" -}}
{{- $svc := .svc -}}
apiVersion: apps/v1
kind: Deployment
metadata:
  name: {{ $svc.name }}
  labels:
    app: {{ $svc.name }}
    {{- include "ggeolmuse.labels" . | nindent 4 }}
spec:
  replicas: {{ $svc.replicaCount }}
  revisionHistoryLimit: {{ .Values.global.revisionHistoryLimit | default 5 }}
  {{- if $svc.strategy }}
  strategy:
    type: RollingUpdate
    rollingUpdate:
      maxUnavailable: {{ $svc.strategy.rollingUpdate.maxUnavailable }}
      maxSurge: {{ $svc.strategy.rollingUpdate.maxSurge }}
  {{- end }}
  selector:
    matchLabels:
      app: {{ $svc.name }}
  template:
    metadata:
      labels:
        {{- include "ggeolmuse.serviceLabels" (dict "name" $svc.name "tier" (dig "labels" "tier" "" $svc)) | nindent 8 }}
    spec:
      {{- if .Values.global.aws.serviceAccount.create }}
      serviceAccountName: {{ $svc.name }}
      {{- end }}
      securityContext:
        {{- include "ggeolmuse.podSecurityContext" . | nindent 8 }}
      {{- with include "ggeolmuse.multiNodeScheduling" (dict "name" $svc.name "Values" .Values) }}
      {{- . | nindent 6 }}
      {{- end }}
      {{- /* config-server 자신은 대기 없음 */}}
      {{- if ne $svc.name .Values.configServer.name }}
      initContainers:
      - name: wait-for-config-server
        image: {{ .Values.global.initContainer.image }}
        command:
        - sh
        - -c
        - |
          echo "Waiting for Config Server to be ready..."
          # 시도마다 3초 제한, 응답 없는 연결을 TCP 시간 제한(약 2분)까지 기다리지 않음
          until timeout 3 wget -q --spider http://config-server:9090/actuator/health 2>/dev/null; do
            echo "Config Server is not ready yet. Retrying in 5 seconds..."
            sleep 5
          done
          echo "Config Server is ready!"
        securityContext:
          {{- include "ggeolmuse.securityContext" . | nindent 10 }}
        resources:
          {{- toYaml .Values.global.initContainer.resources | nindent 10 }}
      {{- end }}
      {{- with include "ggeolmuse.imagePullSecrets" $ }}
      {{- . | nindent 6 }}
      {{- end }}
      containers:
      - name: {{ $svc.name }}
        image: {{ include "ggeolmuse.image" (dict "Values" .Values "repository" $svc.image.repository "tag" $svc.image.tag "Chart" .Chart) }}
        imagePullPolicy: {{ .Values.global.imagePullPolicy }}
        ports:
        - containerPort: {{ $svc.service.port }}
        env:
        {{- if and (include "ggeolmuse.secretFiles" .) $svc.secretFiles }}
        - name: SPRING_CONFIG_ADDITIONAL_LOCATION
          value: optional:configtree:/etc/secrets/
        {{- end }}
        {{- /* config-server 와 같은 설정 리포 커밋을 지정해 읽음, 커밋이 바뀌면 파드가 다시 뜸 */}}
        {{- if ne $svc.name .Values.configServer.name }}
        - name: SPRING_CLOUD_CONFIG_LABEL
          value: {{ .Values.configServer.gitLabel | default "main" | quote }}
        {{- end }}
{{- end }}

{{/*
자바 서비스 컨테이너의 공통 뒷부분, resources 부터 volumes 까지
인자: svc · Values · Chart
*/}}
{{- define "ggeolmuse.javaPodTail" -}}
{{- $svc := .svc -}}
{{- $secretFiles := and (include "ggeolmuse.secretFiles" .) $svc.secretFiles -}}
        {{- if $svc.resources }}
        resources:
          {{- toYaml $svc.resources | nindent 10 }}
        {{- end }}
        {{- with include "ggeolmuse.preStop" . }}
        {{- . | nindent 8 }}
        {{- end }}
        securityContext:
          {{- include "ggeolmuse.securityContext" . | nindent 10 }}
        volumeMounts:
          {{- include "ggeolmuse.tmpVolumeMount" . | nindent 10 }}
          {{- include "ggeolmuse.otelVolumeMount" . | nindent 10 }}
          {{- if $secretFiles }}
          - name: secrets
            mountPath: /etc/secrets
            readOnly: true
          {{- end }}
        startupProbe:
          {{- include "ggeolmuse.startupProbe" (merge (dict "port" .Values.global.management.port) $svc.probes.startup) | nindent 10 }}
        readinessProbe:
          {{- include "ggeolmuse.readinessProbe" (merge (dict "port" .Values.global.management.port) $svc.probes.readiness) | nindent 10 }}
        livenessProbe:
          {{- include "ggeolmuse.livenessProbe" (merge (dict "port" .Values.global.management.port) $svc.probes.liveness) | nindent 10 }}
      volumes:
        {{- include "ggeolmuse.tmpVolume" . | nindent 8 }}
        {{- include "ggeolmuse.otelVolume" . | nindent 8 }}
        {{- /* 파일 이름은 앱이 읽는 플레이스홀더 이름 */}}
        {{- with $secretFiles }}
        - name: secrets
          secret:
            secretName: ggeolmuse-secrets
            items:
              {{- range $path, $key := . }}
              - key: {{ $key }}
                path: {{ $path }}
              {{- end }}
              {{- with include "ggeolmuse.kafkaPasswordKey" (dict "Values" $.Values "name" $svc.name) }}
              - key: {{ . }}
                path: KAFKA_PASSWORD
              {{- end }}
        {{- end }}
{{- end }}

{{/*
자바 서비스 Deployment 전체
svc 값: secretFiles(prod 파일 이름 → 비밀 키) · extraSecrets(dev env 이름 = 비밀 키) · secretEnv(dev env 이름 → 비밀 키) ·
keycloakClientEnv(공개 주소 · 클라이언트 ID) · env
인자: svc · Values · Chart
*/}}
{{- define "ggeolmuse.javaDeployment" -}}
{{- $svc := .svc -}}
{{- include "ggeolmuse.javaPodHeader" . }}
        - name: SERVER_PORT
          value: {{ $svc.service.port | quote }}
        - name: SPRING_APPLICATION_NAME
          value: {{ $svc.name | quote }}
        {{- with include "ggeolmuse.kafkaPasswordKey" (dict "Values" .Values "name" $svc.name) }}
        - name: KAFKA_USERNAME
          value: {{ $svc.name | quote }}
        {{- if not (include "ggeolmuse.secretFiles" $) }}
        - name: KAFKA_PASSWORD
          {{- include "ggeolmuse.secretRef" (dict "Values" $.Values "key" .) | nindent 10 }}
        {{- end }}
        {{- end }}
        {{- include "ggeolmuse.springEnv" . | nindent 8 }}
        {{- if not (include "ggeolmuse.secretFiles" .) }}
        {{- range $svc.extraSecrets }}
        - name: {{ . }}
          {{- include "ggeolmuse.secretRef" (dict "Values" $.Values "key" .) | nindent 10 }}
        {{- end }}
        {{- range $name, $key := $svc.secretEnv }}
        - name: {{ $name }}
          {{- include "ggeolmuse.secretRef" (dict "Values" $.Values "key" $key) | nindent 10 }}
        {{- end }}
        {{- end }}
        - name: JAVA_OPTS
          value: {{ include "ggeolmuse.otelJavaOpts" (dict "Values" .Values "xmx" $svc.xmx) }}
        {{- include "ggeolmuse.otelEnv" (dict "Values" .Values "serviceName" $svc.name "version" $svc.image.tag) | nindent 8 }}
        {{- if $svc.keycloakClientEnv }}
        - name: KEYCLOAK_PUBLIC_URL
          value: {{ .Values.global.keycloak.publicUrl | quote }}
        - name: KEYCLOAK_RESOURCE
          value: {{ .Values.global.keycloak.clientId | quote }}
        {{- end }}
        {{- range $k, $v := $svc.env }}
        - name: {{ $k }}
          value: {{ $v | quote }}
        {{- end }}
{{- include "ggeolmuse.javaPodTail" . }}
{{- end }}
