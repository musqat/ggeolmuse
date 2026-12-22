# 공식 이미지에 OS 패치를 얹고, 백업이 쓰지 않는 gosu(root 로 시작할 때 권한을 낮추는 도구)를 지움
FROM postgres:15.20-alpine@sha256:9b8a3e9df409af98166c2faa940273f65a7a09fe4d5639c12027106aaaf3f8c1
# 날짜가 바뀌면 아래 레이어를 다시 만듦
ARG PATCH_DATE
RUN apk upgrade --no-cache
RUN rm /usr/local/bin/gosu
USER postgres
