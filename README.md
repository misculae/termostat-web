# Rapsodie Termostat Google

Aplicație Android nativă pentru controlul termostatului ESP32 prin MQTT/TLS.

## Conexiune
- Broker: EMQX Serverless, TLS pe portul 8883
- Utilizator MQTT: `misculae_esp32`
- Topicuri: `misculae/termostat/senzor`, `misculae/termostat/comanda`, `misculae/termostat/stare`

Parola MQTT se introduce la prima pornire și se păstrează criptat folosind Android Keystore. Nu este inclusă în surse.

## Build
GitHub Actions construiește automat APK-ul debug la fiecare push pe `main`. APK-ul apare ca artifact în secțiunea Actions a repository-ului.
