#!/bin/sh
# Starts the Premisave AI service inside the container.
#
# Render, Heroku, Railway, Cloud Run and similar platforms choose the port and pass it in PORT.
# The application reads SERVER_PORT, so PORT is copied to it.
set -eu

if [ -n "${PORT:-}" ]; then
  export SERVER_PORT="$PORT"
fi

# shellcheck disable=SC2086
exec java $JAVA_OPTS -jar /app/app.jar
