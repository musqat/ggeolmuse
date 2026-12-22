# 프론트엔드 Dockerfile
FROM node:22@sha256:7c400d78797d8cbe3f6bb21d2227b86af4cd24b0014cc9f62ff989cc16de988e AS build

# K8s 환경용 기본값이 있는 빌드 인자
ARG VITE_API_URL=/api
ARG VITE_KEYCLOAK_URL=http://app.localhost/auth
ARG VITE_KEYCLOAK_REALM=muscathan
ARG VITE_KEYCLOAK_CLIENT_ID=ggeolmuse-frontend

# 빌드용 환경 변수
ENV VITE_API_URL=$VITE_API_URL
ENV VITE_KEYCLOAK_URL=$VITE_KEYCLOAK_URL
ENV VITE_KEYCLOAK_REALM=$VITE_KEYCLOAK_REALM
ENV VITE_KEYCLOAK_CLIENT_ID=$VITE_KEYCLOAK_CLIENT_ID

WORKDIR /app

# package.json과 package-lock.json 복사
COPY package*.json ./

# 잠금 파일 그대로 의존성 설치
RUN npm ci

# 소스 코드 복사
COPY . .

# 빌드
RUN npm run build

# Nginx 서버
FROM nginx:alpine@sha256:25a0ee122bb000ec1286aa01f6dd34c8e01fb1a2c730e723398c513093cdc2c8

# 베이스 이미지가 늦게 따라오는 알파인 보안 패치를 빌드 날짜마다 새로 받음
ARG PATCH_DATE
RUN apk upgrade --no-cache

# 빌드된 파일을 nginx로 복사
COPY --from=build /app/dist /usr/share/nginx/html

# nginx 설정 파일 복사
COPY nginx.conf /etc/nginx/nginx.conf
COPY security-headers.conf /etc/nginx/security-headers.conf

# 게이트웨이를 다른 출처로 부르는 빌드(compose · E2E)만 CSP connect-src 에 더하는 주소, 운영 이미지는 같은 출처만
ARG CSP_CONNECT_SRC
RUN if [ -n "$CSP_CONNECT_SRC" ]; then \
      sed -i "s#connect-src 'self';#connect-src 'self' $CSP_CONNECT_SRC;#" /etc/nginx/security-headers.conf && \
      grep -q "connect-src 'self' $CSP_CONNECT_SRC;" /etc/nginx/security-headers.conf; \
    fi

RUN chown -R 10001:10001 /var/cache/nginx

USER 10001

EXPOSE 8080

CMD ["nginx", "-g", "daemon off;"]