#!/usr/bin/env bash
# Prints the rows of each table of the database of this server, to compare two databases (GPW-200).
set -euo pipefail
source "$(dirname "$0")/database-client.sh"
count_rows
