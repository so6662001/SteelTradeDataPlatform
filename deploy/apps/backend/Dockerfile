# 六个后端应用共用的镜像做法。不在镜像里编译：jar 是宿主机上 ./mvnw package 打好的，
# 由 deploy/env.sh 复制到构建目录里（app.jar），再用这个文件构建。不要直接 docker build，用 deploy/env.sh up-apps。
#
# 基础镜像由 deploy/env.defaults 里的 APP_JRE_IMAGE 给出，写明了版本和摘要。
# 镜像里没有任何密码和密钥，运行时从环境变量来。

ARG JRE_IMAGE

# 第一步：把 jar 拆成几层。依赖很少变，放在下面的层里；应用自己的代码放在最上面一层，重新构建时只换这一层。
FROM ${JRE_IMAGE} AS layers
# 这个标记让 deploy/env.sh 能认出自己构建的旧镜像并清理掉，不碰别的镜像
LABEL sdp.test-env.build="true"
WORKDIR /work
COPY app.jar app.jar
RUN java -Djarmode=tools -jar app.jar extract --layers --destination extracted

FROM ${JRE_IMAGE}
LABEL sdp.test-env.build="true"
# 不用管理员身份运行
RUN groupadd --system --gid 10001 sdp \
 && useradd --system --uid 10001 --gid sdp --no-create-home --shell /usr/sbin/nologin sdp
WORKDIR /app
COPY --from=layers /work/extracted/dependencies/ ./
COPY --from=layers /work/extracted/spring-boot-loader/ ./
COPY --from=layers /work/extracted/snapshot-dependencies/ ./
COPY --from=layers /work/extracted/application/ ./
USER sdp
# 堆大小等参数由环境变量 JAVA_TOOL_OPTIONS 给（deploy/env.defaults 里的 APP_JAVA_OPTS）
ENTRYPOINT ["java", "-jar", "app.jar"]
