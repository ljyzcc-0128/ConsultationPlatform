FROM eclipse-temurin:17-jre-alpine
WORKDIR /app
# 中文字体：晶彩卡片封面图由 Graphics2D 渲染中文，alpine 基础镜像默认无中文字形
# （否则渲染为方块）。fontconfig 供 JVM 发现系统字体，code 按 "Noto Sans CJK SC" 命中。
RUN apk add --no-cache fontconfig ttf-dejavu font-noto-cjk
# 实际产物名（pom artifactId=ums-main）：ums-main-0.1.0-SNAPSHOT.jar
COPY target/ums-main-*.jar app.jar
EXPOSE 8080 9999
ENTRYPOINT ["java", "-jar", "app.jar"]