# Dagboken – projektets grundregler

> Hälsodagbok för mående, aktiviteter, mediciner och sjukdomar – **4.0 under ombyggnad**.
> Android/Kotlin · Compose (Material 3 Expressive) · Navigation 3 · MVVM · Hilt · Firestore · Firebase Auth.
> Kravspecifikation: [KRAVLISTA.md](KRAVLISTA.md) · Arkitektur och ombyggnadsplan: [ARKITEKTUR.md](ARKITEKTUR.md) (ADR-001)

Filen gäller vid varje ändring. Detaljerna står i skills i `.claude/skills/` (i projekttrådar
`<namn>`, eller `Dagboken:<namn>` vid krock med ett annat repo) och i pluginen `android:`.

**Svarslängd:** håll chattsvar minimala – inga sammanfattningar, ingen upprepning av vad som gjordes, inga rubriker/listor om inte nödvändigt. Kod, commits och PR-beskrivningar skrivs normalt.
**Modellval:** skill `android:ai-model-choice` (enda källan).

**Plan före kod bara för större ändringar** (nytt beteende, flera lager, datamodell, vägval): plan i
ett issue och Mats ok ("kör" eller `plan-godkänd`). Små fixar och dokument direkt till PR med raden
`Liten ändring: <varför>`. Osäker → större. Skill `android:arbetsregler`.

**Ombyggnaden:** `master` bygger Dagboken 4.0 på ReseApotekets grund (`:core` + `:app`, Firestore
under `users/{uid}`, fyra flikar, designspråket Dimma och teal). 3.27.0 ligger på branchen `legacy`.
Etapper, modell och effort per steg står i [ARKITEKTUR.md](ARKITEKTUR.md); villkor nummer ett är att
**ingen data får tappas** (KRAVLISTA §22, OMB).

## De fem icke-förhandlingsbara reglerna

Gå igenom alla fem innan arbetet är klart.

1. **Datasäkerhet – ingen data får tappas.** Allt i Firestore överlever en
   `tools/db export → import`-rundtur; appen tolererar okända fält och äldre `schemaVersion`. Nytt
   fält eller ny samling → default i `:core`-modellen, tolerant `DocCodec`, `firestore.rules`,
   `tools/db/lib/collections.mjs` och rundturstest i samma ändring. Varje fält 3.x-datan ligger i
   (paritetstabellen, `ParityTableTest`) står kvar och tas aldrig bort; fixturen
   `tools/db/test/fixtures/user.json` har varje fält satt. Skill **data-safety-backup**.
2. **Tester på alla nivåer.** `:core`, ViewModel (Fake + Turbine), Robolectric, Roborazzi, rules
   och rundtur mot emulatorn. Tester tas aldrig bort för att bli gröna; flaky tester är buggar.
   Skill **testing-strategy**.
3. **Kraven hålls aktuella.** Synligt beteende ändrat → [KRAVLISTA.md](KRAVLISTA.md) i samma PR
   (nytt ID, ändrat behåller sitt, borttaget stryks, ombyggnadens ändringar märks *(4.0)*).
   Kravlistan är paritetschecklistan (OMB-6): varje PR bockar av sina krav-ID:n. Skill
   **requirements-kravlista**.
4. **Enhetligt och utan dubbelkod.** Varje elementtyp har exakt en komponent (`ui/components/`,
   diagrammen i `ui/diagram/`), varje interaktionsmönster finns en gång, ingen kopierad logik i
   något lager – inte heller i tester, byggfiler, CI-flöden och `tools/db`. Komposition
   (hjälpklasser, extensions, parametrar) före djupa basklasser. Feature-kod anropar aldrig Material 3
   direkt och hårdkodar aldrig utseende; färg, form, typografi och avstånd kommer från `ui/theme`
   (Dimma och teal) och android-ui. Behövs en variant: en parameter vars default bevarar dagens
   utseende, aldrig en kopia. `UiConsistencyTest` och `cpdCheck` fäller bygget; undantag bara i
   `ui-allowlist.txt` med motivering och Mats ok. Tabellerna: skills **shared-ui-components**,
   **ui-style**, **firestore-data-layer**, **diagram**.
5. **CI-budget.** En PR kostar högst ~8 Actions-minuter, plus instrumenttesterna när PR:en rör koden
   de testar. Tester körs bara när deras kod ändrats. Inget lint eller release-bygge i PR-flödet utan
   beslut. Skill **ci-budget** (enda källan för vad som körs när; NFR-19).

## Mockup före ny GUI

Ny skärm, ny delad komponent eller tydligt ändrat utseende → mockup med påhittad data (aldrig riktig
hälsodata) och Mats ok innan kod (NFR-20). Skills **android:mockup** och **android-projekt**.

## Innan du skriver ny kod

1. **Sök efter befintligt mönster** i `ui/components/`, `ui/common/`, `data/common/`,
   `data/firestore/` och `core/`. Vid en port: läs förlagan (3.x på `legacy`, eller ReseApoteket)
   i sin helhet.
2. **Följ arkitekturen:** MVVM, `StateFlow<UiState>`, sealed events, repository som enda sanning,
   Hilt, fel mappas i datalagret.
3. **Svenska** i allt användarvänt (`strings.xml`); kod och identifierare på engelska;
   commit-meddelanden får vara svenska.
4. **Integritet:** allt i dagboken är hälsodata (GDPR art. 9). Logga aldrig innehåll eller PII,
   persistera aldrig Health Connect-data (HLS-5), checka aldrig in nycklar. `app/google-services.json`
   är incheckad klientkonfiguration, ingen hemlighet. Skill **data-privacy-security**.

## PR-flöde

Innan du är klar: de fem reglerna och mockupen gås igenom; `android:granskare` och `/code-review`
körs på diffen och igen på rättningarna. Stommen står i **android:arbetsflode**, Android-delen i
**android:implement-issue**. PR:er mot
`master`, en i taget. En PR som ändrar appens beteende höjer versionen (**android:release** →
Versionshöjning). Release bara på uttrycklig begäran. Agenten `dagboken-byggare` tar portar,
komponenter, skärmar och CI-filer, `dagboken-arkitekt` datamodell, codecs, import, rules och
migrering; går ett steg fel två gånger flyttas det upp en nivå.

## Bygg & test

```bash
./gradlew :core:test                    # domän, codecs, import, motorer (sekunder, ingen Android SDK)
./gradlew :app:testDebugUnitTest        # ViewModel, Robolectric-UI, UiConsistencyTest
./gradlew :app:verifyRoborazziDebug     # jämför skärmdumpar mot referenser
./gradlew :app:recordRoborazziDebug     # spela in referenser (bara vid avsiktlig designändring)
./gradlew cpdCheck                      # copy-paste-detektor
./gradlew spotlessApply                 # kodstil, före push – inte i CI
./gradlew :app:compileDebugKotlin       # kompilera
node <claude-android>/plugins/android/checks/doc-checks.mjs .           # dokumentkontroller
node --test '.github/scripts/*.test.mjs'                                # repots skripttester
node <claude-android>/plugins/android/hooks/regel4-check.mjs --verify .  # regel 4-kontrollen
```

Kör det du ändrat lokalt före varje push. Emulatortester och läkemedelsmatchningen:
skill **testing-strategy**.

## Arkitektur i korthet

```
Compose → ViewModel (StateFlow<UiState>) → Repository → FirestoreCollection<T> → Firestore (offline-cache, users/{uid})
                                                         ↑ DocCodec<T> i :core
```

`:core` är ren Kotlin/JVM (modeller, codecs, motorer, diagrammatematik, importens läsare); `:app`
har fyra flikar (Idag · Dagbok · Trender · Mediciner). Struktur, datamodell och etapper:
[ARKITEKTUR.md](ARKITEKTUR.md) (enda källan).

## Databasen

Läs med `tools/db` (skill **db-access**, agent **dagboken-db-inspektor**); nyckeln ligger i miljön
som `FIREBASE_SERVICE_ACCOUNT` – be aldrig Mats klistra in en nyckel. Skrivningar bara på
uttrycklig begäran.

## Agenter och skills

Listade med när de används i [.claude/README.md](.claude/README.md). Agenterna svarar bara med
kortrapporten i sin fil. **Lång session:** vid komprimering behålls ändrade filer, issue- och PR-nummer, körda
testkommandon med resultat och öppna ❌ från granskningen.
