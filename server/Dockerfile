# Tally Arbiter für den Cloud-Server, mit Korrektur für Listener-Clients
# (siehe patch-cloud-tally.js). Version bewusst fest auf 3.3.0 – der Patch ist
# dagegen getestet. Bei einem Update erst prüfen, ob der Build durchläuft.
FROM josephdadams/tallyarbiter:3.3.0

COPY patch-cloud-tally.js /tmp/patch-cloud-tally.js
RUN node /tmp/patch-cloud-tally.js /app/dist/index.js
