# Shortcuts for the scripts. Every tool runs in Docker; nothing needs installing on the host.
ARGS ?=
COMPOSE = cd deploy/compose && docker compose -f compose.yaml -f compose.observability.yaml -f compose.logs.yaml
NODE = docker run --rm --user "$$(id -u):$$(id -g)" -e HOME=/tmp -v "$(CURDIR):/src" node:24-alpine sh -c

.PHONY: help env package images dev dev-oidc down smoke check-config test test-java test-python test-builder test-ui it camunda-it conformance verify

help:
	@echo "make dev           build everything and start it; the UI is on http://localhost:23000"
	@echo "make dev-oidc      the same with Keycloak for single sign-on"
	@echo "make down          stop it; the data stays"
	@echo "make smoke         check the running installation from end to end"
	@echo ""
	@echo "make test          unit tests of every part; make -j4 test runs them side by side"
	@echo "make it            all integration tests, against real containers"
	@echo "make camunda-it    only the engine and the orchestrator on a real Camunda"
	@echo "make conformance   only the clients and runtimes, on all four brokers"
	@echo "make check-config  the Compose, Prometheus, collector and Loki files"
	@echo "make verify        test, check-config and it"
	@echo ""
	@echo "ARGS passes Maven options on, for example: make it ARGS='-pl dispatch-ledger -am'"

env:
	scripts/dev-env

package:
	scripts/mvn -q package -DskipTests -DskipITs

images: env package
	$(COMPOSE) build

dev: images
	$(COMPOSE) up -d --wait --wait-timeout 300
	@echo "UI       http://localhost:23000          admin, FIRST_ADMIN_PASSWORD in deploy/compose/.env"
	@echo "Grafana  http://localhost:23001          admin, GRAFANA_PASSWORD"
	@echo "Operate  http://localhost:28088/operate"

dev-oidc: export COMPOSE_PROFILES = camunda,oidc
dev-oidc: export OIDC_ENABLED = true
dev-oidc: dev

# with every profile, or containers of the others would stay
down:
	$(COMPOSE) --profile '*' down

smoke:
	scripts/smoke $(ARGS)

check-config:
	scripts/check-config

test: test-java test-python test-builder test-ui

test-java:
	scripts/mvn -q test $(ARGS)

test-python:
	scripts/test-python

test-builder:
	$(NODE) "cd /src/worker-runtime-js/builder && npm ci --no-audit --no-fund --silent && npm test --silent"

test-ui:
	$(NODE) "cd /src/orchestrator-ui && npm ci --no-audit --no-fund --silent && npm test --silent && npm run lint --silent && npm run build --silent"

it:
	scripts/mvn --docker -q verify $(ARGS)

camunda-it:
	scripts/mvn --docker -q verify -pl zeebe-listener-core,orchestrator-app -am $(ARGS)

conformance:
	scripts/mvn --docker -q verify -pl e2e-tests -am $(ARGS)

verify: test check-config it
