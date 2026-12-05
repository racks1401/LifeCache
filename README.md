# LifeCache

Remembers what happened. Admits what it doesn't know.

An Android app for hackathon problem **SNH-AD-05, "LifeCache: Personal Experience Reconstruction Engine"**.

## The problem

A day leaves fragments everywhere: photos, screenshots, voice notes, location points, calendar entries, messages, documents, app use. They sit as disconnected files, so "what happened during my college presentation last Thursday?" has no easy answer.

## What LifeCache does

It reads those fragments on the phone, puts them on one timeline, groups them into events and answers questions in plain language. It draws a timeline, a coverage bar, an experience graph and a PDF report.

## Direct versus inferred

Every line says which it is.

- **Direct evidence** (solid): a record shows it happened.
- **Inferred** (dashed): the app is reasoning from gaps and plans. It is always hedged ("Likely walked to Library"), carries a reason and what would confirm it, and its confidence never exceeds 0.70.
- **No evidence** (hatched): nothing supports any story, so none is told.

You can confirm or reject an inference, resolve a conflict between two claims, and the choice survives rebuilding.

## Demo screenshots

The screenshots show LifeCache with its synthetic demo data.

| Ask | Timeline | Evidence sheet |
|---|---|---|
| <img src="docs/screenshots/01-ask.png" width="250" alt="Ask screen with suggestions and source counts"> | <img src="docs/screenshots/02-timeline.png" width="250" alt="Demo timeline with coverage and the Seminar Hall stay"> | <img src="docs/screenshots/03-inferred.png" width="250" alt="Evidence sheet explaining the inferred presentation"> |

| Conflict resolution | Experience graph | Privacy |
|---|---|---|
| <img src="docs/screenshots/04-conflict.png" width="250" alt="Team sync conflict with buttons for both claims"> | <img src="docs/screenshots/05-graph.png" width="250" alt="Experience graph with solid direct nodes and dashed inferred nodes"> | <img src="docs/screenshots/06-privacy.png" width="250" alt="Privacy screen confirming the app has no network permission"> |

## Architecture

```mermaid
flowchart LR
  subgraph Sources
    A[Photos and screenshots]
    B[Voice notes]
    C[Calendar]
    D[Documents]
    E[App activity]
    F[Location file import]
    G[Chat export and SMS]
  end
  Sources --> I[Ingest: normalise, dedupe]
  I --> S[(Room: signals)]
  S --> P1[Align times] --> P2[Drop outliers] --> P3[Cluster stays and trips] --> P4[Label places]
  P4 --> P5[Find contradictions] --> P6[Score] --> P7[Infer gaps] --> P8[Build graph]
  P8 --> DB[(Room: events, edges, conflicts)]
  DB --> Q[Query parser and engine] --> U[Compose UI, graph, PDF]
  U -- confirm, reject, trust --> S
```

`app/src/main/java/app/lifecache/domain/` is plain Kotlin with no Android imports and holds the whole pipeline, the query parser and the evaluator.

## The pipeline in plain words

1. **Align.** Each fragment gets one time. A photo has several candidate times; agreeing high-quality ones win. A difference close to a whole timezone step is treated as a camera clock error and noted.
2. **Outliers.** Inaccurate location points that would need impossible speed are dropped and recorded.
3. **Cluster.** Location points become stays and trips. Other records become moments, attached to the stay they fall in. Duplicates are hidden and counted.
4. **Places.** Repeated stays become places. Nights suggest Home, weekday daytime suggests Campus.
5. **Contradictions.** Time conflicts, location outliers, impossible travel, and plans that disagree with where you were.
6. **Score.** Each event's confidence comes from its sources:

   ```
   w = source weight (halved for the 2nd and later record of the same source)
   q = timestamp quality (for location, also lowered by poor accuracy)
   c = 1 - product(1 - w*q)
   c = c + 0.05 per extra distinct source type (at most twice)
   c = c * (1 - 0.25 * severity of the worst open conflict)
   c is clamped to 0.05 .. 0.99
   ```

7. **Infer.** Four rules, first match wins: planned and present; stayed put between two records; travelled between two places; at home overnight. A gap with no rule stays "No evidence".
8. **Graph.** Order, place, file, "inferred from" and conflict links.

Every number lives in `PipelineConfig`.

## Privacy

- The manifest declares neither `INTERNET` nor `ACCESS_NETWORK_STATE`. `checkNoInternet` fails the build if either appears, and the Privacy screen checks the installed app live.
- No analytics, crash reporting, remote fonts or map tiles. Text recognition uses the bundled on-device model.
- Photos and audio are never copied. Message text is kept only as an 80-character snippet, and only if you turn that on.
- Backups are off. "Delete everything" wipes the database, settings, caches and folder access.
- The only way data leaves is a PDF you choose to share.

## Evaluation (synthetic benchmark)

**These numbers come from made-up data with added noise and planted faults. They are not a measure of accuracy on real life.** Three synthetic weeks (5% of records dropped, 45 s time jitter, 20 m location noise), 174 true events, 36 planted conflicts. Run it yourself from Privacy, then Evaluation.

| Metric | Target | Result | |
|---|---|---|---|
| Event recall | at least 0.85 | 0.99 | met |
| Event precision | at least 0.80 | 0.98 | met |
| Mean boundary error | at most 3 min | 1.17 min | met |
| Inference precision | at least 0.60 | 0.24 | **missed** |
| Confidence calibration (ECE, 5 bins) | at most 0.12 | 0.08 | met |
| Planted contradiction recall | at least 0.90 | 0.97 | met |

**Why inference precision misses.** An inference counts as right only if it matches an event the generator deliberately hid. The generator lists only a few hidden events (the presentation, a walk, a study session). Many inferences about things the synthetic person did do, such as attending a lecture on the calendar or staying home through a short gap in location points, have no hidden event to match, so they score as wrong. We left the benchmark as it is rather than change the answer key to improve the score.

**One tuned value.** `stayMaxPointGapMin` was raised from 20 to 35 minutes. With dropped points, 20 split long stays apart (precision 0.71, boundary error 13 min). Event matching: at least 50% time overlap against the longer span, and the same place. Event precision counts stays and trips.

## Build and run

The release build was tested on a Galaxy S23. Android reported a 794 ms cold launch after a fresh install. The on-device test processed 2,000 synthetic signals in 189 ms. The demo query and graph took 24 ms and 7 ms respectively. The hero report rendered as two pages in Android's print preview, with readable evidence labels and intact cards across the page break.

Needs Android Studio (JDK 17 or newer) and the Android SDK. Android 8.0 (API 26) or newer.

```powershell
.\gradlew.bat assembleDebug
.\gradlew.bat testDebugUnitTest lintDebug checkNoInternet
.\gradlew.bat assembleRelease
```

The release APK is signed with the debug key, which is fine for a hackathon and not for a store.

## Demo mode

On first launch choose **Try demo data**. It needs no permissions and loads a made-up week with fictional places. Then ask: *What happened during my college presentation last Thursday?* See [docs/DEMO_SCRIPT.md](docs/DEMO_SCRIPT.md).

To use your own data, choose **Connect my data**, or use the Sources tab. Location history and WhatsApp chats come in as exported files.

## Limitations

- Android keeps only about a week of app usage events, so history builds up from the day you install.
- SMS and chat access are limited by the platform; chats need a manual export, and only the last 90 days of imports are kept.
- No on-device speech recognition: voice notes contribute time and length only.
- Inference is rule based, not a learned model.
- The database is not encrypted beyond Android's own storage protection (no SQLCipher).
- The graph is a visual overview; screen readers should use the timeline, which lists the same items.
- Android only.

## Future work

A Kotlin Multiplatform port of `domain/`, on-device transcription, learned inference with the same honesty rules, a fuller synthetic answer key, and an encrypted database.
