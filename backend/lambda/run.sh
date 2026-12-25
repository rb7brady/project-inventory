#!/bin/sh
# Starts the back end in Lambda. The live settings are chosen in infra/app.yaml.
exec java -XX:MaxRAMPercentage=60 -XX:+UseSerialGC -jar disc-inventory.jar
