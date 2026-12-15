#!/bin/bash
set -euo pipefail

TOPICS_SCRIPT=/opt/kafka/bin/kafka-topics.sh
PARTITIONS=3
REPLICATION_FACTOR=1

topics=(
    ledger.commands.v1
    ledger.commands.v1-dlt
    ledger.events.v1
    ledger.events.v1-dlt
    transfer.events.v1
    transfer.events.v1-dlt
)

for topic in "${topics[@]}"; do
    "$TOPICS_SCRIPT" --bootstrap-server "$BOOTSTRAP_SERVER" --create --if-not-exists \
        --topic "$topic" --partitions "$PARTITIONS" --replication-factor "$REPLICATION_FACTOR"
done

echo "Topics available:"
"$TOPICS_SCRIPT" --bootstrap-server "$BOOTSTRAP_SERVER" --list
