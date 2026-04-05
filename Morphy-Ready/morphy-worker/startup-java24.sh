#!/bin/bash
set -euo pipefail

apt-get update
apt-get install -y ca-certificates curl tar

# Ubuntu 22.04 does not provide openjdk-24-jre-headless via apt.
# Install latest Temurin JDK 24 from Adoptium API.
mkdir -p /opt/jdk24
curl -fsSL "https://api.adoptium.net/v3/binary/latest/24/ga/linux/x64/jdk/hotspot/normal/eclipse" \
  -o /tmp/jdk24.tar.gz
tar -xzf /tmp/jdk24.tar.gz -C /opt/jdk24 --strip-components=1
rm -f /tmp/jdk24.tar.gz

mkdir -p /opt/morphy-worker
gsutil cp gs://morphy_bucket/artifacts/morphy-worker-0.0.1-SNAPSHOT.jar /opt/morphy-worker/
cat >/etc/morphy-worker.env <<EOF
PUBSUB_PROJECT_ID=morphyplatform
PUBSUB_SUBSCRIPTION=morphy-worker-java24-sub
PUBSUB_TOPIC=morphy-jobs
MORPHY_WORKER_SHARD_TAG=java24
MORPHY_WORKER_MAX_DELIVERY_ATTEMPTS=5
MORPHY_WORKER_DEFAULT_STEP_TIMEOUT_MS=1200000
MORPHY_WORKER_LEASE_TIMEOUT_MS=1260000
MORPHY_WORKER_LEASE_HEARTBEAT_MS=60000
MORPHY_WORKER_EXECUTE_CHUNK_SIZE=25000
MORPHY_WORKER_PARALLEL_EXECUTE_ENABLED=true
MORPHY_WORKER_PARALLEL_EXECUTE_THRESHOLD=100000
MORPHY_WORKER_PARALLEL_EXECUTE_SHARD_SIZE=100000
MORPHY_WORKER_STATUS_MAX_ITERATIONS=100
MORPHY_WORKER_STATUS_MAX_PRODUCED_IDS=50
MORPHY_WORKER_STATUS_MAX_FAILURES=50
MORPHY_WORKER_STATUS_PERSIST_FULL_ITERATIONS=true
MORPHY_WORKER_DIAGNOSTICS_ENABLED=true
JAVA_TOOL_OPTIONS=-XX:+UseG1GC -Xms2g -Xmx24g -XX:+HeapDumpOnOutOfMemoryError -XX:HeapDumpPath=/var/log/morphy-worker-oom.hprof
HOSTNAME=$(hostname)
JAVA_HOME=/opt/jdk24
PATH=/opt/jdk24/bin:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin
EOF
cat >/etc/systemd/system/morphy-worker.service <<'EOF'
[Unit]
Description=Morphy Worker
After=network-online.target
Wants=network-online.target
[Service]
Type=simple
EnvironmentFile=/etc/morphy-worker.env
ExecStart=/opt/jdk24/bin/java -jar /opt/morphy-worker/morphy-worker-0.0.1-SNAPSHOT.jar
Restart=always
RestartSec=5
[Install]
WantedBy=multi-user.target
EOF
systemctl daemon-reload
systemctl enable morphy-worker
systemctl restart morphy-worker
