FROM gradle:8.13-jdk17 AS gradle

FROM ghcr.io/cirruslabs/android-sdk:35

COPY --from=gradle /opt/gradle /opt/gradle

ENV PATH="/opt/gradle/bin:${PATH}"
