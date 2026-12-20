# Dev container for building and testing mytime: the JDK that CI uses, git, and
# the Android SDK packages the Gradle build reads. Nothing else; see README.md.
#
# The JDK matches `java-version` and `distribution` in
# .github/workflows/android-build.yml (Temurin 25). Bump them together.
ARG JDK_IMAGE=eclipse-temurin:25.0.5.1_2-jdk-noble@sha256:0538ad255ad3893e3598b0b46f0314ae258481d483428c28f0ec3743602ac210

# ---- Stage 1: fetch the Android SDK packages --------------------------------
# sdkmanager is only needed to install the packages, so it stays in this stage.
FROM ${JDK_IMAGE} AS android-sdk

RUN apt-get update \
    && apt-get install -y --no-install-recommends unzip \
    && rm -rf /var/lib/apt/lists/*

# Android SDK Command-line Tools 24.0, from
# https://developer.android.com/studio#command-line-tools-only
ADD --checksum=sha256:c71a5ad028f8cd0ed744b0876beb0007f93d082a7ba3e215685bb2b6420da9d3 \
    https://dl.google.com/android/repository/commandlinetools-linux-17093898_latest.zip \
    /tmp/cmdline-tools.zip

# - platforms;android-36 is `compileSdk` in mytime/build.gradle.
# - build-tools;36.0.0 and platform-tools are what the Android Gradle Plugin
#   pinned in the root build.gradle asks for. Whatever a later AGP finds
#   missing, it downloads into the SDK on the first build (the licences are
#   accepted below and the SDK directory is writable); update this list to
#   bake it in.
# `yes` exits with SIGPIPE once sdkmanager stops reading, hence no pipefail.
RUN unzip -q /tmp/cmdline-tools.zip -d /tmp \
    && yes | /tmp/cmdline-tools/bin/sdkmanager --sdk_root=/opt/android-sdk --licenses > /dev/null \
    && /tmp/cmdline-tools/bin/sdkmanager --sdk_root=/opt/android-sdk \
        "platforms;android-36" \
        "build-tools;36.0.0" \
        "platform-tools" \
    && rm -rf /opt/android-sdk/.temp /opt/android-sdk/.knownPackages

# ---- Stage 2: the dev container ---------------------------------------------
FROM ${JDK_IMAGE}

# git: mytime/build.gradle derives the version from `git describe`.
# python3: the release-script tests and the coverage summary in scripts/, which
# the CI `build` job also runs.
RUN apt-get update \
    && apt-get install -y --no-install-recommends git python3 \
    && rm -rf /var/lib/apt/lists/*

# Owned by the non-root user so AGP can add a package it finds missing.
COPY --from=android-sdk --chown=ubuntu:ubuntu /opt/android-sdk /opt/android-sdk
ENV ANDROID_HOME=/opt/android-sdk

# `ubuntu` (uid 1000) ships with the base image.
USER ubuntu
