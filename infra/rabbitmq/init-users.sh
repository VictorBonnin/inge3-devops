#!/bin/sh
# Creates one least-privilege identity per microservice, then starts RabbitMQ.
# Permissions follow the matrix documented in rendus/lab07: configure is empty
# for every application because the topology belongs to definitions.json.
set -eu

# The server and rabbitmqctl must share the rabbitmq user's Erlang cookie.
if [ "$(id -u)" = "0" ]; then
  exec gosu rabbitmq sh "$0" "$@"
fi

ensure_user() {
  user="$1"; password="$2"; tags="$3"; configure="$4"; write="$5"; read="$6"
  if rabbitmqctl -q list_users | cut -f1 | grep -qx "$user"; then
    rabbitmqctl -q change_password "$user" "$password"
  else
    rabbitmqctl -q add_user "$user" "$password"
  fi
  rabbitmqctl -q set_user_tags "$user" $tags
  rabbitmqctl -q set_permissions -p / "$user" "$configure" "$write" "$read"
}

provision() {
  until rabbitmqctl -q await_startup >/dev/null 2>&1; do sleep 2; done
  ensure_user "${RABBITMQ_ADMIN_USER:-ops-admin}" "${RABBITMQ_ADMIN_PASSWORD:-ops-admin-dev}" administrator '.*' '.*' '.*'
  ensure_user car-rental-service "${CAR_RENTAL_AMQP_PASSWORD:-car-rental-dev}" "" '^$' '^rental\.events$' '^$'
  ensure_user insurance-service "${INSURANCE_AMQP_PASSWORD:-insurance-dev}" "" '^$' \
    '^(insurance\.events|events\.dead-letter|amq\.default)$' \
    '^(insurance-service\.rental-events.*|rental-query\.events.*)$'
  ensure_user pricing-service "${PRICING_AMQP_PASSWORD:-pricing-dev}" "" '^$' \
    '^events\.dead-letter$' '^pricing-service\.rental-events.*$'
  touch /tmp/rabbitmq-users-ready
  echo "init-users: identities provisioned"
}

rm -f /tmp/rabbitmq-users-ready
provision &
exec docker-entrypoint.sh rabbitmq-server
