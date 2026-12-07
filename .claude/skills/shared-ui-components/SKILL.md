---
name: shared-ui-components
description: "Regel 4 i Dagboken (NFR-9): samma elementtyp ser ut och beter sig likadant överallt och varje sak finns på ett ställe. Enda källan för komponent-, ram- och byggstenstabellerna (i referensfiler) och förbudslistan. Ladda alltid vid UI, skärmar, komponenter, interaktionsmönster, formulär, listor, beräkningar eller liknande kod på två ställen. Trigger-ord: knapp, kort, postkort, listrad, fält, dialog, ark, snackbar, tomt tillstånd, arkivera, radera, redigera, dubbelkod, återbruk, EntityListScreen, EditorState, UiConsistencyTest, cpdCheck, allowlist."
---

# Enhetligt och utan dubbelkod

**Invariant:** en elementtyp = en komponent, ett interaktionsmönster = en ram, en sorts
logik = ett ställe. Två skärmar som visar eller gör samma sak ska se ut och bete sig
identiskt. Skillnader uttrycks **bara** med parametrar på den delade delen.

Denna skill är **enda källan** för tabellerna i [komponenter.md](komponenter.md) och [byggstenar.md](byggstenar.md). `CLAUDE.md`, andra skills och
agenter länkar hit – de kopierar dem inte. Tabellerna under **Utseende** och **Beteende** i komponenter.md läses
av `UiConsistencyTest` och jämförs med de publika composables i `ui/components` och `ui/diagram` (se
*Dokumentdrift*). Håll formatet: en rad per komponent, komponentnamnet i backticks först i
kolumn två. Komponenter som ännu inte är byggda står **bara** i *Planerade komponenter*.

> Katalogen kommer från ReseApoteket (ARKITEKTUR.md → Komponentkatalog) och syns i
> `ComponentGallery`. Utseendet följer Dimma och teal (skill `ui-style`); kort- och radstandarden
> för postkort, listrader och sektionskort är **NFR-15–18** och går före allt nedan.
> De exakta API:erna bakom kolumnen *Bygger på* är verifierade i `VerifiedApisTest` (`app/src/test`) – gissa aldrig ett API-namn.
>
> **android-ui:** en rad märkt *(android-ui)* är en komponent eller ram ur biblioteket android-ui
> (`se.kodhast.ui.components`, version i `gradle/libs.versions.toml`); appen har ingen egen kopia, och
> Dagbokens utseende kommer från temat (`DagbokenTheme` → `AppTheme`) och bibliotekets parametrar.
> `UiConsistencyTest` kräver att en märkt komponent finns i biblioteket och inte i `ui/components`, och
> att den har skärmdump som appens egna; i galleriet står den i bibliotekets sektioner (android-ui:s
> `UiConsistencyTest` håller dem fullständiga), och Dagbokens `UiConsistencyTest` kräver plats bara för appens egna. En skillnad som saknar parameter
> löses i biblioteket – aldrig med en lokal kopia.

## Tabellerna

- **[komponenter.md](komponenter.md):** *Utseende* (elementtyp → enda tillåtna komponent), *Beteende* (interaktionsmönster → enda tillåtna ram) och *Planerade komponenter*. Läs den innan en komponent, skärm eller ett mönster byggs eller ändras.
- **[byggstenar.md](byggstenar.md):** *Kod* – delade byggstenar i andra lager (data, motorer, formatterare, testhjälpare). Läs den innan logik skrivs som kan finnas redan.

## Förbjudet

Kontrolleras av `UiConsistencyTest` (Konsist) i bygget och av pluginens hook `regel4-check`
direkt efter varje filändring. De exakta mönstren står **bara** i
`app/src/test/resources/ui-forbidden.txt` (enda källan, `mönster<TAB>ersättning`), och
undantag bara i `ui-allowlist.txt`. Att hooken och testet tolkar filen likadant bevisas av
`ui-forbidden-examples.txt`, som båda kör – ändras ett mönster, lägg till ett exempel där. I korthet:

- **Feature-kod** (Kotlin i ett ui-paket utom `ui/components`, `ui/diagram`, `ui/theme`, `ui/common` –
  även filer direkt under `ui/`):
  - Material 3-komponenter och layoutelement som har en motsvarighet i tabellerna i komponenter.md –
    t.ex. kort, knappar, kryss, växlar, reglage, fält, menyer, dialoger, sheets, avdelare, chips,
    progress, snackbar, `LazyColumn`/`LazyRow`, `Scaffold`, `SwipeToDismissBox`.
  - Hårdkodat utseende: färger, former, textstilar (även `MaterialTheme.typography` – använd
    `AppTypography`) och literala dp för storlek och padding.
  - **Tillåtet:** `Text` med en `AppTypography`-stil, `Icon` (android-ui:s `UiR.drawable.ic_*`, domänikonerna i appens `res/drawable`),
    `Column`/`Row`/`Box` och `Spacer` med `Spacing`.
- **All kod utom `ui/theme/` och `ui/components/`:** `ExperimentalMaterial3ExpressiveApi` (opt-in
  för Expressive). Behövs ett Expressive-API i en skärm → bygg eller utöka en delad komponent.
- **All kod utom `data/firestore/`** – även `di/` och `ui/`: `FirebaseFirestore`,
  `CollectionReference`, `DocumentReference`. Därför ligger `FirestoreModule` i `data/firestore/`.
- **All kod utom `di/`:** `Dispatchers.IO`/`Default`/`Main`/`Unconfined` (`[dispatchers]`). Klassen tar en
  `CoroutineDispatcher` med `@IoDispatcher` eller `@DefaultDispatcher` från `di/DispatchersModule`
  (skill `android:kotlin-coroutines`).
- **All kod i `ui/`** – även `ui/components/`, `ui/common/` och `ui/diagram/`: `Channel(` och `.receiveAsFlow(`
  för engångshändelser (`[events]`). Händelsen blir ett fält i tillståndet som skärmen kvitterar
  (`EditorUiState.done`/`failure` + `EditorEvents`; skill `android-projekt`, Flöden).
- **ViewModels** som heter `*EditViewModel` och inte exponerar en `EditorState`.
- **UiState-typer** (data classes som heter `*State` och sealed interfaces `*UiState` i `ui/`)
  utan `@Immutable` eller `@Stable`. Listor, kartor och mängder i dem är `ImmutableList`/`ImmutableMap`/`ImmutableSet`;
  modellerna och motorerna från `:core`, `DataError` och datum-/tidstyperna räknas som stabila via `app/compose-stability.conf` (skill `android:compose-expert`).
- **All kod utom `ui/diagram/`:** diagrambiblioteket Vico (`[vico]`) – ett diagram byggs alltid med
  komponenterna i `ui/diagram`. `ui/diagram` räknas som delad kod (inte feature-kod) och får rita själv.
- **I `ui/components/` och `ui/diagram/`:** publik komponent utan skärmdump (ljust + mörkt) eller utan plats i
  `ComponentGallery`.
- **Undantag:** en rad i `ui-allowlist.txt` (`fil:symbol – motivering`). Undantaget gäller bara
  träffar vars matchade text överlappar symbolen – andra förbjudna mönster på samma rad stoppas
  ändå. En rad utan symbol eller motivering fäller hooken och bygget. Filen är tom som
  standard. Varje ny rad kräver användarens uttryckliga ok i PR:en.

## Dokumentdrift

`UiConsistencyTest` läser tabellerna under **Utseende** och **Beteende** i [komponenter.md](komponenter.md) och jämför
med de publika `@Composable`-funktionerna i `ui.components` och `ui.diagram`:
- komponent i koden men inte i tabellen → bygget faller ("lägg till raden i shared-ui-components");
- komponent i tabellen men inte i koden → bygget faller ("ta bort raden eller bygg komponenten").

*Planerade komponenter* jämförs inte. En ändring av komponenter.md kör därför app-testerna i CI
(skill `ci-budget`).

## `cpdCheck` (copy-paste-detektor)

PMD CPD för Kotlin över `core/src`, `app/src/main`, `app/src/test`, `app/src/sharedTest` och
`app/src/androidTest`, tröskel ca 80 tokens. Fäller bygget. En träff betyder: bryt ut till en av
byggstenarna i byggstenar.md eller utöka en ram. Tröskeln höjs inte för att "det bara är lite likt".

## Arbetsflöde

1. Slå upp elementtypen, mönstret eller behovet i tabellerna. Finns det → använd det.
2. Räcker det inte → **utöka** med en parameter vars default bevarar nuvarande utseende
   och beteende. Uppdatera bara de skärmdumpar som avsiktligt ändras.
3. Något nytt behövs → ny delad del i rätt paket, rad i tabellen, test, skärmdump, plats i
   `ComponentGallery` – och visad i mockup först (skill `android:mockup` och `android-projekt`). En port från 3.x flyttar
   raden från *Planerade komponenter* till *Utseende*.
4. Delade delar utökas i en egen commit **före** featuren som behöver dem.
5. Två ställen gör nästan samma sak → bryt ut innan det tredje kommer.
6. En ändring av en elementtyp eller ett mönster görs på ett ställe och slår igenom överallt.

## Anti-mönster

- Lokal `Card { }` eller `Button { }` "bara här".
- Egen `Slider {}` eller egen `Canvas`-graf i en skärm i stället för den delade komponenten.
- Kopierad `CheckRow` med annan färg i en feature-mapp.
- Radering som bekräftas på ett ställe men sker direkt på ett annat.
- Postkort som expanderar vid tryck eller har en åtgärd som bara nås via svep (NFR-15/16).
- Egen `LazyColumn` med eget tomt tillstånd.
- Repository som anropar Firestore direkt.
- Två ViewModels med samma dirty/validera/spara-logik.
- Samma felmeddelande eller text formulerad på två sätt.
- En regeltabell kopierad till en annan fil i stället för en länk hit.
