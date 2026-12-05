# AutoBuilder (Fabric 26.3)

Clientseitiger Litematica-Bauassistent für Minecraft 26.3.

## v0.2.0 – Entwicklungsstand

- **V** öffnet und schließt das Menü.
- Litematic-Dateien über Litematicas eigenen Loader laden.
- Litematica-Vorschau wird über die normalen Litematica-Platzierungen angezeigt.
- Schemata 1–16-mal nebeneinander entlang der X-Achse platzieren.
- Vor dem Bauen wird das gesamte Schematik-Volumen gescannt.
- Hindernisse im Bauvolumen werden von außen nach innen freigeräumt.
- Der Bau folgt anschließend einem festen Schicht-/Reihenplan (Y, Z, X).
- In Einzelspielerwelten kann der Spieler selbstständig über sichere, bereits geladene Laufwege zum Ziel gehen.
- Beim Abbauen und Platzieren richtet der Spieler die Kamera auf den Zielblock aus.
- Der Builder wartet auf die tatsächliche Blockänderung, bevor er eine Position als erledigt markiert.
- Blöcke werden zuerst in der Hotbar und danach im Hauptinventar gesucht; Material aus dem Hauptinventar wird vorübergehend in die Hotbar getauscht.
- Materialvorschau zeigt benötigte, vorhandene und fehlende Block-Items.

## Wichtige Einschränkung für Multiplayer

Die automatische Bewegung, das automatische Abbauen und das automatische Platzieren sind in dieser Version **auf lokale Einzelspielerwelten beschränkt**. Auf HugoSMP und anderen Multiplayer-Servern stehen nur Litematica-Vorschau und Materialliste zur Verfügung. Die Materialliste ist eine Einkaufshilfe; sie führt keine Kaufbefehle aus und löst keine automatischen Käufe aus.

Der Grund ist nicht nur technische Sicherheit: HugoSMP verpflichtet Nutzer zur Einhaltung der Serverregeln und untersagt insbesondere Cheating, Hacking, unerlaubte/modifizierte Clients und Exploits. Automatisches Spielen oder automatisierter Bau kann als unerlaubter Vorteil eingestuft werden. Vor einer Nutzung solcher Funktionen auf einem Server wäre eine ausdrückliche Freigabe des Teams nötig.

## Voraussetzungen

- Minecraft Java 26.3
- Java 25
- Fabric Loader 0.20.1+
- Fabric API 0.167.0+26.3+
- Litematica 0.29.2+ für 26.3
- MaLiLib 0.30.3+ für 26.3

Litematica und MaLiLib müssen zusätzlich im Mods-Ordner installiert sein.

## Nutzung

1. Lege deine `.litematic`-Datei in `.minecraft/schematics` (Unterordner sind möglich).
2. Starte Minecraft mit Fabric 26.3, Litematica und MaLiLib.
3. Drücke **V** und wähle eine Schematik. Litematica rendert die Vorschau in der Welt.
4. Stelle über **− / +** ein, wie oft das Bauwerk nebeneinander gedruckt werden soll.
5. Kontrolliere die Vorschau und die Materialliste.
6. In einer Einzelspielerwelt **Starten** drücken. Der Builder räumt zuerst das Schematik-Volumen frei und baut dann systematisch. Mit **Stoppen** kann jederzeit abgebrochen werden.

## Sicherheitsgrenzen

- Der Navigator läuft nur auf bereits geladenen Blöcken und benötigt einen festen Boden sowie zwei freie Blöcke Körperhöhe.
- Unbekannte/unbeladene Chunks, Flüssigkeiten und geschützte/unzerstörbare Blöcke werden nicht automatisch durchquert oder abgebaut.
- Die Freiräumung betrifft nur das Volumen der ausgewählten Litematica-Platzierungen, nicht beliebige Bereiche außerhalb davon.
- Große Schematics sind auf maximal 500.000 Positionen begrenzt.
- Komplexe Block-Entity-Daten, spezielle Rotationen/Metadaten und komplizierte Redstone-/Mechanik-Blöcke benötigen weiterhin eine manuelle Kontrolle.
- Das ist ein neuer Entwicklungsstand. Vor dem Einsatz eine Kopie der Welt sichern und zuerst mit einer kleinen Schematik testen.

## Build

Mit JDK 25 und Gradle 9.8.0: `gradle build`. Die JAR liegt danach in `build/libs/`.

GitHub Actions baut den Mod und veröffentlicht die Vorschau-JAR für den Feature-Branch.
