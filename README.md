# NFD Weather

Wetter für Android, auch ohne Google (GrapheneOS). **Stand:** 0.3, frühe Version.

- Jetzt, die nächsten 24 Stunden und 10 Tage, jeder Tag auch Stunde für Stunde
- Wann es wie viel regnet, Wind und Böen, UV und gefühlte Temperatur
- Regenradar der letzten zwei Stunden als Film, mit eigener Karte in der App. Lücken im Radarnetz sind grau
- Meldung vor Gewittern, Sturmböen und Regen, nachts still, außer es kommt bald ein Gewitter
- Mehrere Orte, auf Wunsch auch der ungefähre Standort
- Zwei Widgets und eine Kachel für die Schnelleinstellungen
- Ohne Internet bleibt der letzte Stand sichtbar
- Sicherung in einen Ordner, als lesbare Datei

Die Warnungen rechnet die App aus der Vorhersage. Sie ersetzen keine amtlichen Warnungen.

Kein Konto, keine Google-Dienste. An [Open-Meteo](https://open-meteo.com/) gehen nur die Orte, die man ansieht, auf etwa einen Kilometer gerundet. An [RainViewer](https://www.rainviewer.com/) geht der Kartenausschnitt, aber nur, wenn man das Radar öffnet. Den Standort liest die App nur, während sie offen ist.

## Installieren

In [Obtainium](https://github.com/ImranR98/Obtainium) die Adresse dieses Repos eintragen: `https://github.com/NFD-Joel/NFD-Weather`

## Für Entwickler

Aufbau und Gestaltung stehen im [Profil der NFD-Apps](https://github.com/NFD-Joel/app-template/blob/main/NFD-APPS.md). Entwickelt wird auf `dev`, jeder Push auf `main` ist ein Release.

Wetterdaten: [Open-Meteo.com](https://open-meteo.com/), Lizenz [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/). Radar: [RainViewer](https://www.rainviewer.com/). Karte: [Natural Earth](https://www.naturalearthdata.com/), gemeinfrei, verpackt mit `scripts/map.py`.
