# 공식 이미지에 OS 패치를 얹음
FROM curlimages/curl:8.24.0@sha256:7e4453d5b75226300a567e6b7b865d8c0da503d1550bbf5cd57849d69c8d9d4c
USER root
# 날짜가 바뀌면 아래 레이어를 다시 만듦
ARG PATCH_DATE
RUN apk upgrade --no-cache
USER curl_user
