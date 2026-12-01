# ADR 0004: Benutzerkontext, Kontobezug und Dublettenerkennung

Status: Fachliche Richtung vom 17.11.2026, ergänzt am 19.11.2026.
Die konkreten Schnittstellenfelder sind offen.
Der ursprüngliche Beschluss zum Überspringen bekannter Buchungen vor Kafka
wurde durch [ADR 0005](0005-deduplication-in-persistence.md) abgelöst.
[ADR 0006](0006-csv-row-hash.md) legt den Zeilenhash für das MVP fest und
stellt die Unterscheidung identisch exportierter Buchungen zurück.

## Kontext

Die Parser erzeugen für jede Zeile eine neue UUID. Kontoidentität fehlt im
internen Modell und in den Events. Wiederholte sowie überlappende Exporte
können dieselben Buchungen enthalten. Mehrere Konten einer Bank müssen
unterscheidbar bleiben.

## Entscheidung

- Beim CSV-Import die Benutzer-ID als Pflichtangabe in `X-User-Id`
  entgegennehmen. Die Zuordnung muss über beide Eventstufen bis in den
  gespeicherten Datensatz erhalten bleiben.
- Die eigene IBAN aus dem CSV-Export ermitteln und alle Buchungen der Datei
  diesem Konto und der Benutzer-ID zuordnen. Mehrere Konten pro Benutzer sind
  möglich. Die Kontozuordnung pro Profil steht in der
  [Profilbeschreibung](../specs/001-csv-import/csv-profiles.md).
- Der Zeilenhash geht gemäß ADR 0006 in den Buchungsschlüssel ein.
  Die spätere Unterscheidung identischer Datensätze bleibt offen.
- Persistence verwendet die stabile Buchungsidentität, um erneut gelieferte
  identische Buchungen ohne zweiten Datensatz oder Änderung zu verarbeiten.

## Alternativen und Konsequenzen

Unabhängige Verarbeitung jedes Imports ohne Dublettenschutz sowie eine reine
Warnung mit manueller Auswahl wurden für das gewünschte Verhalten nicht gewählt.
Eine Beschränkung auf ein Konto pro Bank wurde nicht gewählt.

Eine zufällige Event-ID identifiziert eine Veröffentlichung. Eine über
Wiederimporte stabile Buchungs-ID identifiziert den Umsatz. Eine Benutzer-ID
kann mehrere Konten abdecken. Die Kontoidentität ist deshalb ein eigener Wert.
Der HTTP-Header liefert die fachliche Benutzerzuordnung. Eine Prüfung der
Identität und der Zugriffsrechte erfordert einen eigenen Mechanismus.

## Erwogene Alternative für Buchungs-IDs

Wo ein Profil eine nachweislich stabile und eindeutige Bankreferenz liefert,
die Buchungs-ID aus Benutzer-ID, Konto-ID, Quelle und dieser Referenz ableiten.
Die Bestandteile eindeutig kodieren, falls daraus ein Hash erzeugt wird.
Felder wie `Kundenreferenz` oder `Mandatsreferenz` erst nach Prüfung ihrer
Semantik als Identität verwenden.

Die geprüften Exportbeispiele liefern keine für alle Umsätze verwendbare
Bankreferenz. Die gewählte Alternative für das MVP steht in ADR 0006.

## Umsetzung und Nachweis

[Domänenregeln](../domain.md), [Import-Spec](../specs/001-csv-import/spec.md)
und [offene Entscheidungen](../open-questions.md).
