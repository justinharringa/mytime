# Dev container for building and testing mytime: the JDK that CI uses, git, and
# the Android SDK packages the Gradle build reads. Nothing else; see README.md.
#
# The JDK matches `java-version` and `distribution` in
# .github/workflows/android-build.yml (Temurin 25). renovate.json groups this
# image with that setting so they are bumped in one PR.
ARG JDK_IMAGE=eclipse-temurin:25-jdk-noble@sha256:4b8048a40721206a8880e8cd3a6a699fb3d94be4afb5c8ff587bbd8b303149a1

# ---- Stage 1: fetch the Android SDK packages --------------------------------
# sdkmanager is only needed to install the packages, so it stays in this stage.
FROM ${JDK_IMAGE} AS android-sdk

RUN apt-get update \
    && apt-get install -y --no-install-recommends curl unzip \
    && rm -rf /var/lib/apt/lists/*

# Android SDK Command-line Tools 22.0. Deliberately not the newest: from 23.0
# on, `sdkmanager` is a shim that downloads the "latest" Android CLI binary
# when it runs, which no checksum here could pin. 22.0 is the last release
# whose sdkmanager is the self-contained Java tool.
# (curl and sha256sum rather than `ADD --checksum`, which older Docker
# builders reject.)
ARG CMDLINE_TOOLS_ZIP=commandlinetools-linux-15859902_latest.zip
ARG CMDLINE_TOOLS_SHA256=4e4c464f145a7512b57d088ac6c278c03c9eea610886b35a5e0804e74eedf583
RUN curl -fsSL -o /tmp/cmdline-tools.zip "https://dl.google.com/android/repository/${CMDLINE_TOOLS_ZIP}" \
    && echo "${CMDLINE_TOOLS_SHA256}  /tmp/cmdline-tools.zip" | sha256sum -c -

# - platforms;android-37.1 is `compileSdk` in mytime/build.gradle.
# - build-tools;36.0.0 and platform-tools are what the Android Gradle Plugin
#   pinned in the root build.gradle asks for. Whatever a later AGP finds
#   missing, it downloads into the SDK on the first build (the licences are
#   accepted below and the SDK directory is writable); update this list to
#   bake it in.
# `yes` exits with SIGPIPE once sdkmanager stops reading, hence no pipefail;
# the `test` lines check what the two sdkmanager runs were for.
RUN unzip -q /tmp/cmdline-tools.zip -d /tmp \
    && yes | /tmp/cmdline-tools/bin/sdkmanager --sdk_root=/opt/android-sdk --licenses > /dev/null \
    && test -s /opt/android-sdk/licenses/android-sdk-license \
    && /tmp/cmdline-tools/bin/sdkmanager --sdk_root=/opt/android-sdk \
        "platforms;android-37.1" \
        "build-tools;36.0.0" \
        "platform-tools" \
    && test -f /opt/android-sdk/platforms/android-37.1/android.jar \
    && test -x /opt/android-sdk/build-tools/36.0.0/aapt2 \
    && test -x /opt/android-sdk/platform-tools/adb \
    && rm -rf /opt/android-sdk/.temp /opt/android-sdk/.knownPackages

# ---- Stage 2: the dev container ---------------------------------------------
FROM ${JDK_IMAGE}

# git: mytime/build.gradle derives the version from `git describe`.
# openssh-client: git needs it to fetch and push over an SSH remote.
# python3: the release-script tests and the coverage summary in scripts/, which
# the CI `build` job also runs.
RUN apt-get update \
    && apt-get install -y --no-install-recommends git openssh-client python3 \
    && rm -rf /var/lib/apt/lists/*

# In the non-root user's home so that AGP can add a package it finds missing:
# when the host user's uid is not 1000, the dev container tooling renumbers
# `ubuntu` to match and re-owns its home directory, and nothing else.
COPY --from=android-sdk --chown=ubuntu:ubuntu /opt/android-sdk /home/ubuntu/android-sdk
ENV ANDROID_HOME=/home/ubuntu/android-sdk

# `ubuntu` (uid 1000) ships with the base image.
USER ubuntu
