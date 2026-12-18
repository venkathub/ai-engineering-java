#!/usr/bin/env bash
# WHAT: stop every module started by start-all.sh.
pkill -f -- '-1.0.0-SNAPSHOT.jar' && echo "stopped" || echo "nothing running"
