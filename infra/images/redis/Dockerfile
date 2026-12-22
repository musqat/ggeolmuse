# 공식 이미지에 OS 패치를 얹음
FROM redis:7.4.12-alpine@sha256:7f7d30b7fdd09467bac58198a1f166dd69789d348d4fe859cccb20e0cf287fbe
# 날짜가 바뀌면 아래 레이어를 다시 만듦
ARG PATCH_DATE
RUN apk upgrade --no-cache
