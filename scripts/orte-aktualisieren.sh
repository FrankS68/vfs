#!/bin/sh
# Erzeugt die Ortsliste fuer die automatischen Orts-Tags aus GeoNames
# (https://www.geonames.org, Lizenz CC BY 4.0): alle Orte mit mindestens
# 5000 Einwohnern als Name, Breite, Laenge, Laendercode.
#
#   sh scripts/orte-aktualisieren.sh
#
# Ergebnis: src/main/resources/geo/orte.tsv.gz (wird eingecheckt).
set -eu
cd "$(dirname "$0")/.."
TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT
curl -fsSL -o "$TMP/cities5000.zip" https://download.geonames.org/export/dump/cities5000.zip
unzip -q -o "$TMP/cities5000.zip" -d "$TMP"
# Spalten: 2 name, 5 latitude, 6 longitude, 9 country code
awk -F '\t' 'BEGIN { OFS = "\t" } { printf "%s\t%.4f\t%.4f\t%s\n", $2, $5, $6, $9 }' "$TMP/cities5000.txt" \
  | LC_ALL=C sort > "$TMP/orte.tsv"
mkdir -p src/main/resources/geo
gzip -n -9 -c "$TMP/orte.tsv" > src/main/resources/geo/orte.tsv.gz
echo "$(wc -l < "$TMP/orte.tsv") Orte nach src/main/resources/geo/orte.tsv.gz geschrieben"
