# Structured curriculum content | تنظيم المحتوى التعليمي

This is the authoring foundation for Rtiqa Global, not a second learning engine. A curriculum pack stores knowledge once, with stable IDs, and compiles a review-pending draft to the existing Ktor curriculum/course/unit/lesson DTOs and Android interactive payload shape. It is not a PDF viewer or a production importer.

## First pack

`curriculum/ye/grade-01/science-part-01/`: Yemen grade 1 science, part 1 (2017 edition indicated by secondary listings). The index contains 4 units and 14 lessons; all 14 have original Arabic/English draft teaching content, 28 measurable objectives, 42 observe/explain/apply teaching steps with narration scripts, 14 guided activities and 28 mastery checkpoints, and 42 planned media records. The content is a reviewable starting point, **not** an authenticated transcription or an endorsed official curriculum. The original PDF could not be examined directly. Book title/edition, lesson headings and reported page numbers come from:
- https://yemenpedia.com/y/g1-sci-1/ (secondary index and page references)
- https://www.yemenbooks.com/2021/06/Book-Sciences-Part-1-First-Grade-Yemen.html (secondary listing identifies a 2017 Aden edition)
- Unit 1 lesson-level secondary summaries referenced in the lesson table.
- Reference PDF link listed by the index: https://yemenpedia.com/y/books/g1-sci-1.pdf (not verified by opening).

The teaching prose, tasks, feedback and English translations are authored drafts rather than copied textbook excerpts. Review the specific edition and rights before distributing any curriculum-aligned content. Part is not assumed to equal semester; semester remains unset pending verification.

## Authoring tables

Each pack is one book/edition/part. CSV UTF-8 tables use exact machine-readable headers, stable ASCII IDs and explicit ordering, and can be edited in a spreadsheet editor as text using UTF-8/CSV. Do not resave them with a locale-specific delimiter or translate the header names. The seven source tables are:

| Table | Key | Parent / fields |
|---|---|---|
| books | book_id | framework code/title, country, education system, programme, stage, grade, semester (if verified), part, language, subject, Arabic/English title and description, edition, source, verification, rights |
| units | unit_id | book_id, order, Arabic/English title/description, source page |
| lessons | lesson_id | unit_id, order, source page/link, bilingual summary/title, estimated minutes, topic, earlier prerequisite, review status |
| objectives | objective_id | lesson_id, ordered skill code, bilingual outcome and evidence |
| steps | step_id | lesson_id, order, observe/explain/apply, titles, explanations and separate narration script in both languages |
| activities | activity_id | lesson_id and objective_id, order, practice/mastery, interaction, bilingual instructions/options/feedback/hint/evidence and explicit correct option when scored |
| media | asset_id | lesson_id and step/activity owner id, kind, locale, descriptions, accessible alternatives, delivery, production status, local path, published URL, checksum and license |

Nonexistent assets have `PLANNED` status and empty path, URL, SHA and license cells. Never manufacture media URLs or approvals. On the existing renderer, guided practice becomes a supervised/individual practical instruction; multiple-choice checkpoints use the actual interactive format. The authoring compiler does not introduce a general-purpose drag-and-drop/image-hit-testing engine, automatic speech recognition, live competitions or a new 3D game. The debug-only body preview below includes a small original tappable diagram. Media plans and narration are retained for future audio/illustration production; no recorded audio or distributable approved asset package is included. The debug-only lesson includes a generated text payload and uses an installed local TTS voice when available.

The data model separates content from consumers. The existing Android UI currently understands Arabic and English, so the first schema explicitly carries both; extending runtime translations and content-language columns for additional languages requires a future version. Country and framework metadata are not hardcoded to Yemen in the converter. Real ISO membership, framework acceptance and legal rights remain human/server review requirements; the local validator checks country/locale syntax.

## Compile and test locally (Python 3.10+, no external libraries)

From the repository root:

```sh
python3 -B -m unittest discover -s scripts -p test_curriculum_content.py -v
python3 -B scripts/curriculum_content.py curriculum/ye/grade-01/science-part-01 --output /tmp/rtiqa-science-draft.json
python3 -B scripts/curriculum_content.py curriculum/ye/grade-01/science-part-01 --check /tmp/rtiqa-science-draft.json
```

The compiler checks exact table headers/count, CSV/UTF-8 size limits, unique IDs (including across tables), parent/child relations, same-lesson objective and asset ownership, contiguous ordering, earlier prerequisites, bilingual content, phase order, mastery coverage, option uniqueness and answer range, source HTTPS URLs, source page/minute bounds, and planned media status. It rejects fabricated media URLs and unchecked publication flags. Output is deterministic JSON; existing output files are not overwritten. The draft plan carries sources, original learning objects, narration, review requirements, and requests with the current DTO fields. It is intentionally not stored as a duplicate dataset in Git.

## Integration with the existing authoring API

Review the locally generated plan, only in a non-production environment. No script here makes network requests, uses credentials, creates records or publishes.

1. Authorized curriculum administrator resolves the shared `framework_code` in the existing framework registry, or creates it with `framework_request` through `POST /api/v1/courses/curricula`. Reuse existing frameworks rather than creating duplicates.
2. Authorized educator resolves/creates a **draft** course via `POST /api/v1/courses` with `course_request` plus the real server `curriculumFrameworkId` UUID; verify the expected tenant, course, status and edition. Framework retains `IN_REVIEW` and the course `DRAFT`, `REVIEW_PENDING`. Do not choose a production course.
3. Resolve or create units with `POST /api/v1/courses/{courseId}/units`, in `unit_order`. Save server UUIDs keyed by authoring IDs. Do not use the authoring string as a database UUID. Treat create operations as non-idempotent: inspect before retrying, and never execute a blind duplicate import.
4. Prepare a local bindings JSON with `pack_id`, `course_id` and a `unit_ids` object mapping every authoring unit ID to its **real, server-allocated UUID**. The binder validates every mapping, rejects missing/extra/duplicate/zero UUIDs, and emits lesson POST bodies with real `unitId` only after IDs are supplied. Example command (the mapping is prepared by the authorized operator; no dummy IDs are supplied):

```sh
python3 -B scripts/curriculum_content.py curriculum/ye/grade-01/science-part-01 --bind /tmp/review-course-bindings.json --output /tmp/rtiqa-lesson-requests.json
```

5. Inspect/execute only authorized draft requests via `POST /api/v1/courses/{courseId}/lessons` or use the existing update routes if the lesson already exists. The existing authorization and composite same-course unit constraint must be used; the offline binder cannot verify the server tenant or existing records. Keep the generated files outside Git.
6. Existing `LessonInteractivePayload` understands summaries, steps, takeaways and checkpoints, including bilingual options/zero-based correct index. The compiler adds guided practice as a text step and fallback lesson content; a current Android build still needs end-to-end testing with a real draft course. Authoring order does not enforce prerequisite locking or global competition in the existing player.

## Before release

- Obtain the actual authorized book edition, verify source page references and scope with the responsible educator.
- Record permissions for content and any media, and qualified teacher/editor review for scientific accuracy, pedagogy, accessibility and translation.
- Produce original visual aids and reviewed voice recordings; ensure files, their checksums and licenses are real; implement a reviewed format and verified offline bundle for them. Do not set offline-download eligibility until tested.
- Add a controlled, idempotent server-side import/approval workflow only after the content pack and mapping are accepted; the present tool is a draft-only authoring compiler, not a trusted approval or publishing mechanism.
- Test Android, backend, consent/privacy and offline learner experience in a dedicated test environment before any launch. No real learner data, keys, production configuration or migration changes are needed for this branch.

## العربية

نعتمد ملف CSV مستقل لكل جدول، ونربط السجلات بالمعرّفات بدل تكرار المعلومات داخل كل درس. نبدأ بمسودة علوم أول ابتدائي (الجزء الأول)، ثم نستطيع إنشاء حزم لمواد ودول أخرى وفق الهيكل نفسه. الروابط المنشورة مصادر مرجعية فقط؛ أما وسائط التعليم فمسجلة كأصول مخططة لا ملفات وهمية. لا توجد عملية نشر أو تغيير لقاعدة البيانات أو الخادم في هذه الأداة. الخطوة التالية بعد مراجعة المعلم والطبعة الأصلية هي إدخال المسودة في بيئة اختبار عبر الواجهات الحالية واختبار التعلم الفعلي دون اتصال.

## Unified block-engine trial (debug builds only)

Open **Courses & curricula → Try interactive lessons (My body · Ohm’s law)**, then select either sample. Both run through the same ordered `CurriculumPilotContent` renderer and `PilotProgress` state machine. The version-2 preview format uses stable lesson/block IDs, explicit order, `block_type`, `payload_json`, and `accessibility_json`. The compiler converts the already-authored Grade 1 science tables; no new copy of those tables is needed. `curriculum/pilots/ohms_law.json` retains the original bilingual Ohm’s law lesson, predictions, two trials, explanations and three checkpoints from commit `8604b40727aa433ec547b7943c5b6f90d406420c` on `codex/ohms-law-learning-pilot`. Its native circuit lab and fixed-resistor calculation were reused with a callback adapted to the block engine. No branch was merged. Neither sample claims official textbook or page verification.

Supported blocks: explanation, explore (registered body diagram), prediction, formula (plain-text notation, **not** a LaTeX interpreter), simulation (registered voltage/resistance trials), and quiz. Blocks and translations are declarative; new native widget types require implementation and tests. Both validation layers reject unknown fields/types, duplicate IDs, inconsistent order, invalid choice indexes and unregistered widgets. No external URLs, HTML, executable payloads, or downloaded code are rendered. Formula text is displayed literally. The compiler and assets are bounded to 32 KiB per lesson.

The shared player keeps navigation visible, uses RTL/LTR, provides accessible diagram descriptions and equivalent touch targets, requests the installed offline TTS reader, and explicitly handles missing voices. All scored checks must be answered correctly; the result includes first-try accuracy. Progress uses the existing DataStore, separated by lesson and account/guest (stable block ID and bounded exercise state). Temporary lab settings survive recreation but reset to the beginning of that trial after leaving. There is no server-grade claim or cross-device sync. Clear data or uninstall removes this local progress. No database migrations, new server endpoints, external media or production catalog writes are introduced. The underlying current production course player is not replaced. Integrating the block format into the existing backend curriculum contract and verified content package/Room storage is a later review step; this is not a second curriculum database.

The entry and route remain gated by `BuildConfig.DEBUG`; both lessons are bundled only from `src/debug/assets`. These internal samples are usable by visitors and existing accounts; no auth or tenant policy changes.

Regenerate and verify:
```sh
python3 -B scripts/curriculum_preview.py --write
python3 -B scripts/curriculum_preview.py --check
python3 -B -m unittest discover -s scripts -p 'test_curriculum*.py' -v
bash gradlew :app:testDebugUnitTest --tests 'com.rtiqa.mobile.ui.curriculum.*' :app:lintDebug :app:assembleDebug
```

The existing branch-specific workflow tests the engine, validates both packed assets and creates an internal APK artifact. Physical low-end-device performance, screen-reader use, offline installed Arabic voice quality and teacher review remain manual release checks. No launch, signing or production deployment is performed.
