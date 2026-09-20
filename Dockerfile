# 多阶段构建：先用 Maven 打包，再放进精简的 JRE 运行时镜像。
# 构建：docker build -t fruit-shop-backend:latest .
# 运行（凭据一律通过 -e 注入，不要烘焙进镜像）：
#   docker run -d --name fruit-shop-backend -p 8080:8080 \
#     -e DB_URL="jdbc:mysql://host.docker.internal:3306/ai_fruit_store" \
#     -e DB_USERNAME=root -e DB_PASSWORD=*** \
#     -e JWT_SECRET="<至少 32 字节的随机串>" \
#     -e LLM_API_KEY=sk-*** \
#     -e LLM_BASE_URL=https://api.deepseek.com/v1 \
#     -e LLM_MODEL=deepseek-flash \
#     fruit-shop-backend:latest

# ---------- Stage 1: 构建 ----------
FROM maven:3.9-eclipse-temurin-25 AS builder

WORKDIR /build

# 先只复制依赖描述文件，让依赖层可以被 Docker 缓存复用
COPY pom.xml .
RUN mvn -B dependency:go-offline

COPY src ./src
RUN mvn -B clean package -DskipTests

# ---------- Stage 2: 运行 ----------
FROM eclipse-temurin:25-jre

# 以非 root 用户运行，降低容器逃逸风险
RUN groupadd --system app && useradd --system --gid app --home /app app

WORKDIR /app

COPY --from=builder /build/target/*.jar app.jar

# 本地文件上传的落盘目录（未配置 OSS 时使用）
RUN mkdir -p /app/uploads && chown -R app:app /app

USER app

EXPOSE 8080

# 容器内存感知：让 JVM 按 cgroup 限制自动设置堆大小
ENV JAVA_OPTS="-XX:MaxRAMPercentage=75.0 -Dfile.encoding=UTF-8"

HEALTHCHECK --interval=30s --timeout=3s --start-period=40s --retries=3 \
    CMD ["sh", "-c", "curl -fsS http://localhost:8080/actuator/health || exit 1"]

ENTRYPOINT ["sh", "-c", "java $JAVA_OPTS -jar app.jar"]
