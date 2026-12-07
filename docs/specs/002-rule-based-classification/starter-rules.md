# Startkatalog und Startregeln für Spec 002

Status – für Spec 002 beschlossen. Die mitgelieferte Konfiguration umfasst
zwölf Kategorien, die aufgeführten Namenszuordnungen und 28 Regeln. Die
Prüffälle sind synthetisch. Die Abdeckung bei realen Bankexporten wird
anhand beschrifteter Fälle separat geprüft.

## Kategorien

| ID | Anzeigename | Umfang |
| --- | --- | --- |
| `groceries` | Lebensmittel und Supermarkt | Buchungen identifizierter Supermärkte. Bei einem gemischten Einkauf gilt die Kategorie für den gesamten Umsatz. |
| `home-improvement` | Baumärkte | Buchungen identifizierter Baumärkte. |
| `fuel` | Tanken | Buchungen identifizierter Tankstellen. |
| `drugstore` | Drogerieeinkäufe | Buchungen identifizierter Drogeriemärkte. |
| `housing` | Wohnen und Miete | Wohnungsmiete einschließlich ausdrücklich bezeichneter Kalt- und Warmmiete sowie Stromzahlungen an Naturwerke und E.ON. Bei Ausgaben gilt auch `Miete` als Hinweis, sofern keine spezifischere Regel greift. |
| `utilities` | Energie und Versorgung | Energie- und Versorgungszahlungen. Die Startregeln decken ausdrückliche Strom- und Gasabschläge ab. |
| `transport` | Mobilität | Ausgaben und zuordenbare Erstattungen für Verkehr und Mobilität. Die Startregeln decken Bahnzahlungen ab. |
| `dining` | Gastronomie | Gastronomieumsätze einschließlich Bäckereien. |
| `insurance` | Versicherungen | Versicherungsbeiträge. |
| `salary` | Lohn und Gehalt | Eingänge mit ausdrücklichem Hinweis auf Lohn- oder Gehaltszahlung. |
| `transfer` | Eigene Umbuchungen | Für ausdrücklich konfigurierte Regeln reserviert. Der mitgelieferte Regelsatz hat dafür keine Regel, weil RawTransaction die eigene Konto-IBAN und keinen verlässlichen Gegenkonto-Bezug enthält. |
| `uncategorized` | Nicht kategorisiert | Rückfall für gültige Buchungen ohne passenden Regeltreffer. |

## Namenszuordnungen

Die folgenden exakten Aliase gelten nach der [Textnormalisierung](plan.md#klassifizierungslogik).
Schreibweisen, die allein durch Großschreibung oder Leerraum abweichen,
werden bereits durch die Normalisierung erfasst.

| Alias-ID | Alias im Gegenparteinamen | Kanonischer Name |
| --- | --- | --- |
| `aldi-sued-alias` | `ALDI SUED` | `ALDI SÜD` |
| `db-vertrieb-alias` | `DB Vertrieb GmbH` | `Deutsche Bahn` |
| `mcdonalds-apostrophe` | `McDonald’s` | `McDonald's` |

## Mitgelieferte Regeln

Die höchste passende Priorität gewinnt. Im mitgelieferten Stand hat die
Kombination aus Gegenpartei und eindeutigem Zweck Vorrang vor den
Händlerregeln. Diese stehen über den reinen Zweckregeln.
Innerhalb einer Zeile müssen alle angegebenen Bedingungen erfüllt sein.
Ein Gedankenstrich bedeutet, dass die Regel das Feld nicht prüft.
Phrasen im Gegenparteinamen und im Zweck werden an Wortgrenzen gesucht.
Punkte innerhalb von Händlernamen werden über die jeweilige Schreibweise
in der Phrasenliste berücksichtigt. Für mehrdeutige Kurzformen wie
`Aldi` und `SCORE` wird der vollständige Name geprüft.

| Priorität | Regel-ID | Gegenpartei | Phrase im Zweck | Betrag | Kategorie |
| ---: | --- | --- | --- | --- | --- |
| 300 | `paypal-deutsche-bahn` | `PayPal` | `zahlung an deutsche bahn` | negativ | `transport` |
| 260 | `provider-housing-electricity` | `Naturwerke` oder `E.ON` | `Strom` | — | `housing` |
| 240 | `merchant-deutsche-bahn` | `Deutsche Bahn` oder `DB Vertrieb GmbH` | — | — | `transport` |
| 230 | `merchant-rewe` | `REWE` | — | — | `groceries` |
| 220 | `merchant-edeka` | `EDEKA` | — | — | `groceries` |
| 210 | `merchant-lidl` | `Lidl` | — | — | `groceries` |
| 205 | `merchant-supermarkets` | `Kaufland` oder `Penny` oder `Famila` | — | — | `groceries` |
| 200 | `merchant-aldi-nord` | `ALDI NORD` oder `ALDI.NORD` | — | — | `groceries` |
| 190 | `merchant-aldi-sued` | `ALDI SÜD` oder `ALDI SUED` | — | — | `groceries` |
| 185 | `merchant-aldi` | `Aldi` (exakt) | — | — | `groceries` |
| 180 | `merchant-burger-king` | `Burger King` | — | — | `dining` |
| 170 | `merchant-mcdonalds` | `McDonald's` oder `McDonald’s` | — | — | `dining` |
| 168 | `merchant-drugstores` | `Budni`, `dm-drogerie`, `dm drogerie` oder `Rossmann` | — | — | `drugstore` |
| 165 | `merchant-home-improvement` | `OBI`, `Hornbach`, `Bauhaus`, `Hagebau`, `Hagebaumarkt` oder die Schreibweisen von `Mölders Baucentrum` mit Umlaut oder `oe` und Leerzeichen oder Punkt | — | — | `home-improvement` |
| 160 | `merchant-fuel` | `JET`, `Shell`, `Aral`, `Esso`, `TotalEnergies`, `SB Tank`, `Team Tankstelle` oder `AVIA` | — | — | `fuel` |
| 159 | `merchant-score` | `SCORE` (exakt) | — | — | `fuel` |
| 155 | `merchant-bakery` | `Bäckerei` oder `Baeckerei` | — | — | `dining` |
| 153 | `merchant-insurance` | `Cosmos Versicherung`, `CosmosDirekt` oder `Barmenia` | — | — | `insurance` |
| 150 | `purpose-wohnungsmiete` | — | `wohnungsmiete` | negativ | `housing` |
| 140 | `purpose-kaltmiete` | — | `kaltmiete` | negativ | `housing` |
| 130 | `purpose-warmmiete` | — | `warmmiete` | negativ | `housing` |
| 120 | `purpose-stromabschlag` | — | `stromabschlag` | negativ | `utilities` |
| 110 | `purpose-gasabschlag` | — | `gasabschlag` | negativ | `utilities` |
| 100 | `purpose-gehaltszahlung` | — | `gehaltszahlung` | positiv | `salary` |
| 90 | `purpose-lohnzahlung` | — | `lohnzahlung` | positiv | `salary` |
| 80 | `purpose-versicherungsbeitrag` | — | `versicherungsbeitrag` | negativ | `insurance` |
| 75 | `purpose-miete-transporter` | — | `Miete Transporter` | negativ | `uncategorized` |
| 70 | `purpose-miete` | — | `Miete` | negativ | `housing` |

Bei Händlerregeln gilt dieselbe Kategorie auch für
zuordenbare Erstattungen. Das Betragsvorzeichen erhält deren Richtung
für die Auswertung. Bei einer PayPal-Zahlung bleibt PayPal die Gegenpartei.
Die Zweckphrase begründet in diesem Fall die Kategorie.

## Synthetische Prüffälle für die Startkonfiguration

| Gegenpartei | Verwendungszweck | Betrag in EUR | Kategorie | Gewählte Regel |
| --- | --- | ---: | --- | --- |
| `Aldi` | `VISA Debitkartenumsatz` | `-14.00` | `groceries` | `merchant-aldi` |
| `ALDI SUED` | leer | `-41.60` | `groceries` | `merchant-aldi-sued` |
| `ALDI SÜD Filiale 1234` | leer | `-41.60` | `groceries` | `merchant-aldi-sued` |
| `ALDI.NORD/BEISPIELSTADT` | `Kartenzahlung` | `-18.00` | `groceries` | `merchant-aldi-nord` |
| `ALDI TALK` | leer | `-15.00` | `uncategorized` | — |
| `Kaufland` | `VISA Debitkartenumsatz` | `-12.00` | `groceries` | `merchant-supermarkets` |
| `Penny` | `VISA Debitkartenumsatz` | `-23.00` | `groceries` | `merchant-supermarkets` |
| `famila` | `VISA Debitkartenumsatz` | `-34.00` | `groceries` | `merchant-supermarkets` |
| `Hornbach` | `VISA Debitkartenumsatz` | `-45.00` | `home-improvement` | `merchant-home-improvement` |
| `BAUHAUS` | `VISA Debitkartenumsatz` | `-56.00` | `home-improvement` | `merchant-home-improvement` |
| `JET` | `VISA Debitkartenumsatz` | `-67.00` | `fuel` | `merchant-fuel` |
| `SB Tank` | `Kartenzahlung` | `-61.00` | `fuel` | `merchant-fuel` |
| `team Tankstelle Musterstadt` | `Kartenzahlung` | `-51.00` | `fuel` | `merchant-fuel` |
| `SCORE` | `Kartenzahlung` | `-44.00` | `fuel` | `merchant-score` |
| `Avia` | `Kartenzahlung` | `-49.00` | `fuel` | `merchant-fuel` |
| `Budni` | `Kartenzahlung` | `-12.00` | `drugstore` | `merchant-drugstores` |
| `dm-drogerie` | `Kartenzahlung` | `-14.00` | `drugstore` | `merchant-drugstores` |
| `Rossmann` | `Kartenzahlung` | `-16.00` | `drugstore` | `merchant-drugstores` |
| `Hagebaumarkt` | `Kartenzahlung` | `-37.00` | `home-improvement` | `merchant-home-improvement` |
| `Moelders.Baucentrum/Beispielstadt` | `Kartenzahlung` | `-48.00` | `home-improvement` | `merchant-home-improvement` |
| `Bäckerei Beispiel` | `Kartenzahlung` | `-5.50` | `dining` | `merchant-bakery` |
| `Cosmos Versicherung Aktiengesellschaft` | `Kfz-Beitrag` | `-55.00` | `insurance` | `merchant-insurance` |
| `Barmenia Allgemeine Vers. AG` | `Tierversicherung/Vertrag` | `-26.00` | `insurance` | `merchant-insurance` |
| `REWE` | `Erstattung` | `+7.50` | `groceries` | `merchant-rewe` |
| `REWE MARKT` | leer | `-20.00` | `groceries` | `merchant-rewe` |
| `MARKT REWE` | leer | `-22.00` | `groceries` | `merchant-rewe` |
| `TRANSACTION REWE` | leer | `-25.00` | `groceries` | `merchant-rewe` |
| `REWEAR` | leer | `-26.00` | `uncategorized` | — |
| `DB Vertrieb GmbH` | leer | `-23.00` | `transport` | `merchant-deutsche-bahn` |
| `McDonald’s` | leer | `-12.40` | `dining` | `merchant-mcdonalds` |
| `PayPal` | `Zahlung an Deutsche Bahn` | `-23.00` | `transport` | `paypal-deutsche-bahn` |
| `PayPal` | `Zahlung` | `-23.00` | `uncategorized` | — |
| leer | `Wohnungsmiete Oktober` | `-800.00` | `housing` | `purpose-wohnungsmiete` |
| `Hausverwaltung Beispiel` | `Miete Musterweg 1` | `-700.00` | `housing` | `purpose-miete` |
| leer | `Miete Transporter` | `-70.00` | `uncategorized` | `purpose-miete-transporter` |
| `Naturwerke GmbH` | `Abschlag Strom April` | `-56.00` | `housing` | `provider-housing-electricity` |
| `E.ON Energie Deutschland GmbH` | `Abschlag 09 Strom` | `-64.00` | `housing` | `provider-housing-electricity` |
| leer | `Stromabschlag November` | `-64.00` | `utilities` | `purpose-stromabschlag` |
| leer | `Versicherungsbeitrag Januar` | `-49.00` | `insurance` | `purpose-versicherungsbeitrag` |
| leer | `Gehaltszahlung Oktober` | `+2400.00` | `salary` | `purpose-gehaltszahlung` |
| leer | `Gehaltszahlung Oktober` | `-2400.00` | `uncategorized` | — |
| leer | `Umbuchung` | `-200.00` | `uncategorized` | — |
| `REWE` | `Stromabschlag` | `-30.00` | `groceries` | `merchant-rewe` |
| leer | leer | `0.00` | `uncategorized` | — |
