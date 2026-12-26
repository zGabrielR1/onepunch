GO ?= go
NPM ?= npm
.PHONY: help deps build run dev light check android

help:
	@echo 'make deps     install what the web app needs'
	@echo 'make run      build the web app and start the server on http://127.0.0.1:8097'
	@echo 'make dev      web app with live reload, next to a running server'
	@echo 'make light    quick checks, no packages needed'
	@echo 'make check    every check under the memory cap, needs root'
	@echo 'make android  debug APK'

deps:
	$(NPM) ci --prefix web

build:
	$(NPM) run build --prefix web

run: build
	cd server && $(GO) run .

dev:
	$(NPM) run dev --prefix web

light:
	node --max-old-space-size=128 scripts/check-light.mjs

check:
	bash scripts/check.sh

android:
	cd android && ./gradlew :app:assembleDebug
