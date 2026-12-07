# The scan worker (roadmap B2). It runs the scanners on a client's code with
# no internet access, so everything it needs is put in the image here: the
# scanners, the rules and the vulnerability database. Every download is
# pinned to a version and checked against its SHA-256.

# ---- Stage 1: download and check the scanners and the rules.
FROM python:3.12-slim AS tools

# Opengrep: the open source fork of the Semgrep engine (LGPL-2.1).
ADD --checksum=sha256:d6a68a84c01a3d8ee933f60847decf1b4d0fd7791a26833b32b95922baf28974 \
    https://github.com/opengrep/opengrep/releases/download/v2.1.0/opengrep_linux_x86 /tools/opengrep
# Trivy: vulnerable dependencies, risky configuration and secrets (Apache-2.0).
# Gitleaks 8.30.1 is built with an old Go and old libraries that have known
# vulnerabilities, so Trivy's secret scanner is used instead.
ADD --checksum=sha256:c9504e6ff8184b91e8e7266c84ad8538f76347f1e5488e07cb083855883cd9a6 \
    https://github.com/aquasecurity/trivy/releases/download/v0.77.0/trivy_0.77.0_Linux-64bit.tar.gz /tmp/trivy.tar.gz
# The rules: GitLab's SAST rules (MIT). Semgrep's own rules may not be used
# in a hosted service (Semgrep Rules License), so they are not used here.
ADD --checksum=sha256:85978fd4c87fe4e6b2c1f907ccc331c0adca10763eb605cab8e05e9e36057bd3 \
    https://gitlab.com/gitlab-org/security-products/sast-rules/-/archive/v2.10.2/sast-rules-v2.10.2.tar.gz /tmp/rules.tar.gz

WORKDIR /tmp
RUN chmod 0755 /tools/opengrep \
    && tar -xzf trivy.tar.gz -C /tools trivy \
    && tar -xzf rules.tar.gz \
    && /tools/trivy fs --cache-dir /trivy-cache --download-db-only --no-progress --quiet

# Our own rules for risks GitLab's rules do not cover, such as the OWASP Top
# 10 for LLM Applications (roadmap B7b).
COPY rules/ /tmp/tw-rules/

# Only the MIT rule folders: the "rules/" folder of that repository holds
# rules under other licences (LGPL, CC), which we leave out.
WORKDIR /tmp/sast-rules-v2.10.2
RUN mkdir -p /rules \
    && cp LICENSE /rules/LICENSE \
    && for lang in c csharp go java javascript python scala; do \
         find "$lang" -name 'rule-*.yml' -exec cp --parents {} /rules/ \; ; \
       done \
    # One rule has a pattern that Opengrep cannot read (C#, "(...) => true;").
    && rm /rules/csharp/crypto/rule-CertificateValidationDisabled.yml \
    # Our own rules (roadmap B7b), tested first: each rule file has a code
    # file next to it, marked "ruleid" (must be found) and "ok" (must not).
    && /tools/opengrep test /tmp/tw-rules \
    && for lang in python javascript; do \
         mkdir -p "/rules/triagewarden/$lang" \
         && cp /tmp/tw-rules/"$lang"/*.yml "/rules/triagewarden/$lang/" ; \
       done \
    # Every rule must load: Opengrep exits with an error otherwise.
    && mkdir /tmp/empty \
    && /tools/opengrep scan --config /rules --json --quiet /tmp/empty > /dev/null

# ---- Stage 2: the worker.
FROM python:3.12-slim
ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1 \
    HOME=/tmp \
    RULES_DIR=/opt/rules \
    TRIVY_CACHE_DIR=/opt/trivy-cache
# Install the security fixes published since the base image was built.
# hadolint ignore=DL3005
RUN apt-get update && apt-get upgrade -y && rm -rf /var/lib/apt/lists/*
COPY --from=tools /tools/ /usr/local/bin/
COPY --from=tools /rules/ /opt/rules/
COPY --from=tools /trivy-cache/ /opt/trivy-cache/
WORKDIR /app
COPY worker worker
# A numeric user id: Kubernetes and Docker can check it is not root.
RUN useradd --system --uid 10001 --no-create-home worker
USER 10001:10001
CMD ["python", "-m", "worker.main"]
