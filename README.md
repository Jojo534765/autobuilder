# AutoBuilder (Fabric 26.3)

Clientseitiger Litematica-Bauassistent für Minecraft 26.3.

## v0.1.0

- **V** öffnet und schließt das Menü.
- Das Menü zeigt Status und geladene Schematik.
- .litematic-Dateien werden aus dem Litematica-Schematics-Ordner (inklusive Unterordnern) aufgelistet.
- Auswahl lädt die Datei über Litematicas Loader und erstellt eine Platzierung an deiner aktuellen Spielerposition.
- Start/Stop steuert einen vorsichtigen Druckmodus.
- Der Druckmodus nutzt normale Minecraft-Spielerinteraktionen und sucht passende Block-Items zuerst in der Hotbar und danach im Hauptinventar.
- Benötigte Blöcke aus dem Hauptinventar werden vorübergehend mit einer regulären Inventar-Swap-Aktion in die Hotbar genommen und beim Materialwechsel/Stoppen zurückgetauscht.
- Nicht ersetzbare Hindernisse und fehlende Materialien werden gezählt.
- Große Schematics werden auf maximal 500.000 Positionen begrenzt.

## Voraussetzungen

- Minecraft Java 26.3
- Java 25
- Fabric Loader 0.20.1+
- Fabric API 0.167.0+26.3+
- Litematica 0.29.2+ für 26.3
- MaLiLib 0.30.3+ für 26.3

Litematica und MaLiLib müssen zusätzlich im Mods-Ordner installiert sein.

## Nutzung

1. Lege deine .litematic-Datei in .minecraft/schematics (Unterordner sind möglich).
2. Starte Minecraft mit Fabric 26.3, Litematica und MaLiLib.
3. Drücke **V** und wähle eine Schematik. Die Platzierung wird an deiner Position erstellt.
4. Kontrolliere die Litematica-Vorschau und dein Inventar.
5. Drücke im Menü **Starten**. Mit **Stoppen** kannst du jederzeit abbrechen.

## Grenzen von v0.1.0

Diese Version platziert Blöcke, deren Block-Item in der Hotbar oder im normalen Hauptinventar liegt und für die eine angrenzende Stützfläche gefunden wird. Sie baut Hindernisse noch nicht automatisch ab, leert keine Shulker und löst komplexe Blockrotationen oder Block-Entity-Daten nicht selbstständig. Prüfe die Vorschau und sichere deine Welt vor dem Test.

Platzierungen werden über die normale Client-Interaktion ausgelöst; der Mod schreibt keine Blöcke direkt in die Welt.

## Build

Mit JDK 25 und Gradle 9.7.1: `gradle build`. Die JAR liegt danach in `build/libs/`.

GitHub Actions baut den Mod bei Pushes auf den vorgesehenen Branches und veröffentlicht die JAR als Workflow-Artefakt.
