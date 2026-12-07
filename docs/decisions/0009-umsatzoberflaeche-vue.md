# ADR 0009 · Vue 3, TypeScript und Vite für die Umsatzoberfläche

Beschlossen am 07.12.2026 für die erste Version der [Umsatzoberfläche](../specs/005-umsatzoberflaeche/spec.md).

Vue 3 stellt die interaktiven Ansichten im Browser dar. TypeScript beschreibt die Daten der HTTP-Schnittstellen. Vite unterstützt die lokale Entwicklung und erzeugt statische Dateien für die Auslieferung. Node wird für Entwicklung und Build benötigt. [Vue Quick Start](https://vuejs.org/guide/quick-start.html) · [Statischer Vite-Build](https://vite.dev/guide/static-deploy.html)

Als Alternative wurde Next.js betrachtet. Beide Ansätze erlauben die statische Auslieferung. Für YAFS reichen API-Aufrufe aus dem Browser aus. Persistence übernimmt die Auswertung der Umsätze und Classification verwaltet den Regelstand. Damit deckt eine clientseitige Vue-Anwendung die geplanten Ansichten ab. [Next.js Static Exports](https://nextjs.org/docs/app/guides/static-exports)
