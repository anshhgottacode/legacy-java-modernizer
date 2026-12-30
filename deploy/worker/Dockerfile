# Build from a deliberately narrow context produced by build-worker.ps1.
# Only reviewed bundled PetClinic source is executed during the networked seed stage.
FROM maven:3.9-eclipse-temurin-8 AS jdk8
FROM maven:3.9-eclipse-temurin-21 AS maven21
FROM eclipse-temurin:21-jdk AS base
COPY --from=jdk8 /opt/java/openjdk /opt/java8
COPY --from=maven21 /usr/share/maven /opt/maven
ENV JAVA_HOME=/opt/java/openjdk MAVEN_HOME=/opt/maven HOME=/work MAVEN_CONFIG=/work/.m2
ENV PATH=/opt/modernizer:/opt/maven/bin:/opt/java/openjdk/bin:$PATH
ENV MAVEN_OPTS="-Xmx1024m -Djava.io.tmpdir=/work/tmp"
COPY cli.jar /opt/modernizer/cli.jar
COPY mvn-safe run.sh run-artifacts.sh WorkerArtifacts.java index-cache.sh offline-settings.xml seed-extra.xml /opt/modernizer/
RUN groupadd -g 10001 modernizer && useradd -u 10001 -g 10001 -d /work -M modernizer \
    && chmod 0555 /opt/modernizer/mvn-safe /opt/modernizer/run.sh /opt/modernizer/run-artifacts.sh
FROM base AS seed
COPY petclinic /work/input
RUN mkdir -p /work/m2 /work/tmp && chown -R 10001:10001 /work
USER 10001:10001
WORKDIR /work
# This is the trusted bundled source, not an external job. No host cache or credentials.
RUN MODERNIZER_SEED=1 java -Xmx1024m -Djava.io.tmpdir=/work/tmp \
    -Dmodernizer.isolated-worker=true -jar /opt/modernizer/cli.jar upgrade \
    --repo /work/input --mode openrewrite-only --max-retries 0
# Extra concrete versions used by the offline recipe's intermediate dependency transitions.
RUN /opt/maven/bin/mvn -B -f /opt/modernizer/seed-extra.xml -Dmaven.repo.local=/work/m2 \
    org.apache.maven.plugins:maven-dependency-plugin:3.8.1:resolve
# Leave space for the runtime source, workspace, build output and reports.
RUN test "$(du -sk /work/m2 | cut -f1)" -le 1300000
FROM base
COPY --from=seed /work/m2 /opt/seed
RUN /bin/sh /opt/modernizer/index-cache.sh /opt/seed && chmod -R a+rX /opt/seed
USER 10001:10001
WORKDIR /work
ENTRYPOINT ["/opt/modernizer/run.sh"]
