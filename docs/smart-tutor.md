# Smart tutor

## On the phone

The default is on-device study in Arabic or English. Open a lesson and choose **Ask the tutor about this lesson** to use its text. The local tutor supports one binary arithmetic operation, lesson excerpts, gap-fill exercises, two-attempt feedback, three difficulty levels, a two-week revision plan and a few introductory computing topics. It identifies unsupported questions. It does not run a general language model. Changing levels never changes account permissions.

The menu can save the latest chat in the encrypted session store. It keeps at most twelve text exchanges for the matching session, account, organization and lesson. Saving a different conversation replaces that slot. Image exchanges stay out of the saved copy and cloud context. Sign-out and session or organization changes erase the slot. **Clear chat** cancels the in-flight UI operation and deletes the saved copy. Clearing the phone cannot recall an already submitted request. Audio playback selects an installed non-network voice. Dictation uses the phone's speech service and puts editable text in the composer before sending.

## Cloud activation

The service is off by default. Android checks authenticated GET /api/v1/ai/availability only when the learner chooses Gemini. A successful check verifies server configuration and eligibility. Only a completed POST /api/v1/ai/generate is evidence of a provider answer. Old builds without the consent field remain local. Guests, unverified ages, and guardian-reviewed child accounts use on-device tools. A guardian review for general learning does not authorize transmission to the model.

For an approved deployment, use the existing Android Cloud Run project and service identity, with Vertex prediction permission on the selected project. Cloud Build accepts _TUTOR_LOCATION and _TUTOR_MODEL for an approved region and Gemini model with text and JPEG support. Both default to disabled. The build supplies RTIQA_TUTOR_PROJECT, RTIQA_TUTOR_LOCATION and RTIQA_TUTOR_MODEL to the revision. No provider key belongs on the phone. Verify provider availability, data handling, applicable learner permissions, costs and regional requirements before enabling.

Install deploy/ktor-starter/src/main/resources/db/tutor/V1__tutor_budget.sql once in an owner transaction on the Android database after the mobile release schema. It follows the independent Google Auth add-on pattern and does not consume a curriculum migration number. Installation alone cannot start spending. As the owner, insert one budget row with the approved integer daily_limit and learner_limit. Leave enabled false until the staged release is approved. Changing enabled to false stops new reservations without redeployment. Preserve counters during configuration changes.

Each provider attempt, including failures, consumes one global and one learner reservation before network I/O. Limits reset at UTC midnight and attempts are spaced by at least five seconds per user across organizations. These are request limits. Monetary cost also depends on model, image and token usage. Check Cloud billing separately.

Cloud inputs include the new question, language, learning level, at most three recent explicitly shared text turns, and optionally a selected compressed image or a lesson identifier. Ktor looks up the published excerpt through the learner's RLS context. It rejects blocked inputs and incomplete responses, strips image metadata and never persists prompts in the budget tables. Contact-pattern checks cannot detect every personal detail, especially in images.

## Acceptance checks

1. Run Android JVM tests and lint, Ktor tests and the isolated PostgreSQL integration suite. No test needs provider credentials.
2. With no cloud configuration, verify guest arithmetic, Arabic and English, lesson quizzes, offline mode, chat deletion, account switching and interruption on a device.
3. On an approved non-production revision with low quotas, check one verified adult text exchange, a follow-up, an authorized lesson and a non-sensitive worksheet image. Verify refusal for a child and a foreign lesson, quota behavior, timeout recovery and no automatic replay. Check that voice playback stops in the background.
4. Keep live traffic unchanged until the device and provider checks pass.
