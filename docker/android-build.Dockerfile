FROM gradle:9.9.3-jdk25 AS gradle

FROM ghcr.io/cirruslabs/android-sdk:36

COPY --from=gradle /opt/gradle /opt/gradle
COPY --from=gradle /opt/java/openjdk /opt/java/openjdk

ENV JAVA_HOME=/opt/java/openjdk
ENV PATH="/opt/java/openjdk/bin:/opt/gradle/bin:${PATH}"

RUN sdkmanager "platforms;android-35" "build-tools;36.0.0"
