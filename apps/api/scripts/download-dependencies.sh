#!/bin/sh
# Downloads the libraries and plugins of the API, with three tries (GPW-220).
# Maven retries a request that gets 429, but not a file that is cut in the middle, and one of them
# failed the whole build. What a try downloaded stays in ~/.m2, so the next one only asks for the rest.
# "generate-sources" also downloads what generates the code of the gRPC contract (GPW-157) and of the SOAP
# one (GPW-158), which "go-offline" leaves out.
# Run it from apps/api. The Dockerfile and the job "API - build and tests (Maven)" use it.
# RETRY_WAIT: seconds before the second try; the third one waits twice as long.
set -u

wait="${RETRY_WAIT:-15}"
for try in 1 2 3; do
  if sh ./mvnw -B -q dependency:go-offline generate-sources; then
    exit 0
  fi
  echo "The Maven download failed (try $try of 3)." >&2
  if [ "$try" -lt 3 ]; then
    sleep $((wait * try))
  fi
done
exit 1
