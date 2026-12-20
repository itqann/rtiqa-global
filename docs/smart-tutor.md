# Smart tutor for a mixed-age classroom

## How to try it

Open **Smart tutor** in Arabic or English. Guests can use the same learning paths as signed-in learners. Tap **Count the apples** for a spoken 3 + 2 story, touch each apple and pick the total. A wrong choice starts a guided recount. A second miss reveals the steps. The next problem uses completed rounds and whether the learner needed help. Three independent successes raise the tier and assisted work reduces mastery. Learners can request help at any time before answering.

**Study paths** links to the existing handwriting, alphabet and number garden. It also offers three short listening stories, equal shares, a speed and distance experiment, weighted means, two classroom cases and two independent study cases. Numerical paths generate variations. These are starter activities. The application never infers age or grants privileges from the selected path. The speed slider compares the distance travelled with the target at the stated duration.

Read-aloud uses an installed non-network voice in the selected language. The learner can replay, mute or continue visually when a voice is missing. Playback stops when the app is backgrounded or the screen is disposed. The mixed-age tutor has no microphone, image picker or external generative client.

Guided progress consists of completion and mastery counters per path and language. Guests share an encrypted device slot and can clear a path with **Start over**. Signed-in practice has a separate encrypted slot, erased on session replacement, sign-out and school change. No score is submitted to a gradebook, competition or sync queue. The garden retains its existing separate progress store.

## Questions and exercises

Typed questions start with LocalTutor on the phone. It supports arithmetic, gap-fill practice, matching excerpts from an open lesson, a study plan and introductory computing topics. It explicitly identifies unsupported questions. Use **Ask the tutor about this lesson** from the lesson viewer to supply local context. Chat saving is opt-in for signed-in users. The last twelve exchanges are encrypted, scoped to one session, organization and lesson, and cleared by **Clear chat** or an ownership change.

## Optional model on Android

In **Smart tutor**, choose **Offline language model** on the opening card or in the menu. Install the [pinned Qwen3-0.6B-Q8_0.gguf](https://huggingface.co/Qwen/Qwen3-0.6B-GGUF/resolve/1eaf4d9657fe65ad10a51eab76a8db5b363bddaa/Qwen3-0.6B-Q8_0.gguf) by explicit download or file selection. A school can copy the same file to multiple phones for offline import. Use **Use model** for the current conversation. Switching account, changing lesson or clearing the chat resets this choice. The model file remains available across accounts on that device until removed. Licenses are available in the dialog.

The approximately 639 MB file is separate from the APK. Downloading contacts Hugging Face using a separate HTTPS client without Rtiqa credentials, chat content or tracking headers. Network metadata such as the IP address is still visible to the file host. A user can resume a partial download or erase it. Imported data must match the exact pinned SHA-256 before replacing the active file. The app checks the digest again before native loading. Both files live in app-private storage excluded from backup.

The CPU runtime uses llama-android 0.1.1 in a private Android service. It requires a 64-bit ARM process, at least 2700 MiB reported system memory, 950 MiB above the current low-memory threshold and sufficient storage. These are initial safeguards, not a performance guarantee. Generation has a single fresh context and a 90-second response deadline. A cancelled result is discarded. A native step already running can finish before its memory is released. Basic activities do not depend on this runtime.

The model receives one short academic question, the chosen teaching level and at most one relevant sentence when reviewing a lesson. It never receives the chat transcript or account identifiers. Exact arithmetic and practice grading stay deterministic. The app checks common contact, unsafe-topic and instruction patterns, excludes thought channels and rejects incomplete responses. Language and keyword checks do not establish safety or accuracy. Generated explanations have a visible verification reminder. Review Arabic and English outputs for the intended age groups on real devices before release.

## First-party exercises

The two optional exercise requests use first-party Ktor routes. No Gemini activation, new credentials, paid model, database add-on or Cloud Build settings are needed. These exercises use rules and reviewed lesson material. These routes have no external inference client.

- **Daily exercise** fetches GET /api/v1/ai/daily on demand. The fixed URL returns three levels in both languages, based on the UTC date. There is no body, account token, tenant header or query. Normal network metadata still reaches the server. Selection and answer checking happen on the device. When the public service cannot be reached, the app offers a clearly labelled local exercise.
- **School review** is available from a lesson in a school session. On confirmation, the app checks authenticated GET /api/v1/ai/availability for the schoolReview capability. It sends a fixed LESSON_REVIEW_V1 command, lesson ID, language and level to POST /api/v1/ai/generate. The server rejects other prompts, histories and images. It validates the live session and school membership, pending privacy requests, published lesson visibility and permitted learning time. A guardian-reviewed student needs both a reviewed course and a reviewed lesson. The server selects a sentence and a recall term, then returns the masked exercise, answer and hint. No student text or answer is submitted. Access denials do not trigger a second request or silently substitute content.

The optional historical budget SQL is outside the release manifest. Its adult-only rule and tests remain isolated from school access. The former Vertex transport and environment activation have been removed. Legacy wire examples live only under test sources. A different model deployment would need its own review of audience terms, data handling, age-appropriate outputs, reliability and costs.

## Verification

Run the optional CPU check on Ubuntu 24.04 using `python3 -IB scripts/check-tutor-model.py`. It checks the Android pins, downloads verified public files to a temporary directory and tests synthetic Arabic and English questions with the same model and llama.cpp release on Linux. This does not exercise Android JNI or phone audio.

Run Android JVM tests and lint, Ktor tests and PostgreSQL integration checks. Then test on a small phone with Arabic and English offline voice packs and with no voice installed. Check network interruption, repeated taps, account switching and return after closing the app. Before releasing either network action, verify the corresponding Android and Ktor versions together in an isolated environment. No test requires a provider key.
