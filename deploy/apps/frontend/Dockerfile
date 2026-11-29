# 前端的镜像：构建产物加一个网页服务器（Nginx）。不在镜像里构建：产物是宿主机上 pnpm build 出来的，
# 由 deploy/env.sh 放到构建目录里（dist/）。不要直接 docker build，用 deploy/env.sh up-apps。
#
# 基础镜像由 deploy/env.defaults 里的 WEB_NGINX_IMAGE 给出，写明了版本和摘要。

ARG NGINX_IMAGE
FROM ${NGINX_IMAGE}
# 这个标记让 deploy/env.sh 能认出自己构建的旧镜像并清理掉，不碰别的镜像
LABEL sdp.test-env.build="true"
# 镜像自带的默认站点不要
RUN rm -f /etc/nginx/conf.d/default.conf
# templates 下的文件在容器启动时由镜像自带的脚本把 ${变量} 换成环境变量的值，放进 conf.d
COPY default.conf.template /etc/nginx/templates/default.conf.template
COPY security-headers.conf /etc/nginx/snippets/security-headers.conf
COPY dist/ /usr/share/nginx/html/
