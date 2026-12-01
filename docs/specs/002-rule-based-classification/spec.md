# 002: Regelbasierte Klassifizierung

Status: fachlicher Entwurf aus dem bestehenden Architekturziel; keine
Implementierung. Regeln und MVP-Umfang sind vor der Umsetzung zu bestätigen.
Es werden deshalb noch kein detaillierter Plan und keine Implementierungs-
Aufgabenliste als fertig entschieden dargestellt.

## Ziel und Grenzen

Normalisierte Buchungen aus RawTransaction um eine normalisierte Gegenpartei
und eine Kategorie ergänzen. Wiederkehrerkennung ist im bisherigen Zielbild
genannt, ihr Umfang ist noch offen. CSV-Parsing und finale Speicherung gehören
nicht zu diesem Feature.

## Schnittstellen

- Eingang: [RawTransaction](../../../contracts/events/raw-transaction.md).
- Ausgang: [EnrichedTransaction](../../../contracts/events/enriched-transaction.md).
- Komponente: [Classification](../../components/classification.md).

## Vorgeschlagene Akzeptanzkriterien

| ID | Entwurf | Noch erforderlich |
| --- | --- | --- |
| CLS-01 | Ein gültiges Raw-Event wird anhand festgelegter Regeln klassifiziert und als Enriched-Event veröffentlicht. | Regeln, Prioritäten und Testbeispiele. |
| CLS-02 | Ursprüngliche Buchungsinformationen sowie Benutzer, Konto und stabile Buchungs-ID bleiben beim Übergang zu Enriched erhalten. | Identitätsvertrag aus Spec 001 sowie Regeln für Korrektur und erneute Anreicherung. |
| CLS-03 | Unbekannte Gegenparteien führen zu einem ausdrücklich definierten Ergebnis. | Fallback bzw. Fehlerregel; keine Kategorie erfinden. |
| CLS-04 | Wiederzustellung und Versandfehler erzeugen kein unbemerktes fachliches Fehlverhalten. | Consumer-/Producer-Fehler-, Commit- und Idempotenzstrategie. |
| CLS-05 | Wiederkehrkennzeichnung folgt überprüfbaren Regeln oder wird ausdrücklich aus dem ersten Inkrement ausgeschlossen. | Q-08; Historie, Kontobezug und Bedeutung von `false`/unbekannt. |

Offen sind außerdem Regelversionierung und Replay bei Regeländerungen. Die
frühere Angabe „gleicher Händler + regelmäßiger Abstand“ ist noch keine
ausführbare Regel. Entscheidungen Q-07/Q-08/Q-10 stehen im
[Fragenregister](../../open-questions.md).

Erst danach Beispiele zu prüfbaren Kriterien ausarbeiten und Plan/Aufgaben
ableiten. Das vorhandene POM belegt keine Consumer- oder Fachlogik.
