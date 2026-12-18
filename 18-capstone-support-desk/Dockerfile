# WHAT: container image for the capstone. WHY: same artifact runs on laptop, CI and Kubernetes.
# BUILD (from repo root): mvn -pl 18-capstone-support-desk -am package -DskipTests
#                         docker build -t support-desk 18-capstone-support-desk
FROM eclipse-temurin:21-jre
RUN useradd --system --uid 10001 app          # least privilege: do not run as root
WORKDIR /app
COPY target/*.jar app.jar
USER 10001
EXPOSE 8098
# Secrets are injected at runtime (env / Kubernetes Secret), never baked into the image.
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "app.jar"]
