# Smart tutor for a mixed-age classroom

## How to try it

Open **Smart tutor** in Arabic or English. Guests can use the same learning paths as signed-in learners. Tap **Count the apples** for a spoken 3 + 2 story, touch each apple and pick the total. A wrong choice starts a guided recount. A second miss reveals the steps. The next problem uses completed rounds and whether the learner needed help. Three independent successes raise the tier and assisted work reduces mastery. Learners can request help at any time before answering.

**Study paths** links to the existing handwriting, alphabet and number garden. It also offers three short listening stories, equal shares, a speed and distance experiment, weighted means, two classroom cases and two independent study cases. Numerical paths generate variations. These are starter activities. The application never infers age or grants privileges from the selected path. The speed slider compares the distance travelled with the target at the stated duration.

Read-aloud uses an installed non-network voice in the selected language. The learner can replay, mute or continue visually when a voice is missing. Playback stops when the app is backgrounded or the screen is disposed. The mixed-age tutor has no microphone, image picker or external generative client.

Guided progress consists of completion and mastery counters per path and language. Guests share an encrypted device slot and can clear a path with **Start over**. Signed-in practice has a separate encrypted slot, erased on session replacement, sign-out and school change. No score is submitted to a gradebook, competition or sync queue. The garden retains its existing separate progress store.

## Questions and exercises

Typed questions always use LocalTutor on the phone. It supports arithmetic, gap-fill practice, matching excerpts from an open lesson, a study plan and introductory computing topics. It explicitly identifies unsupported questions. Use **Ask the tutor about this lesson** from the lesson viewer to supply local context. Chat saving is opt-in for signed-in users. The last twelve exchanges are encrypted, scoped to one session, organization and lesson, and cleared by **Clear chat** or an ownership change.

The two optional network actions use first-party Ktor routes. No Gemini activation, new credentials, paid model, database add-on or Cloud Build settings are needed. These exercises use rules and reviewed lesson material. There is no general-purpose language model in this build.

- **Daily exercise** fetches GET /api/v1/ai/daily on demand. The fixed URL returns three levels in both languages, based on the UTC date. There is no body, account token, tenant header or query. Normal network metadata still reaches the server. Selection and answer checking happen on the device. When the public service cannot be reached, the app offers a clearly labelled local exercise.
- **School review** is available from a lesson in a school session. On confirmation, the app checks authenticated GET /api/v1/ai/availability for the schoolReview capability. It sends a fixed LESSON_REVIEW_V1 command, lesson ID, language and level to POST /api/v1/ai/generate. The server rejects other prompts, histories and images. It validates the live session and school membership, pending privacy requests, published lesson visibility and permitted learning time. A guardian-reviewed student needs both a reviewed course and a reviewed lesson. The server selects a sentence and a recall term, then returns the masked exercise, answer and hint. No student text or answer is submitted. Access denials do not trigger a second request or silently substitute content.

The optional historical budget SQL is outside the release manifest. Its adult-only rule and tests remain isolated from school access. The former Vertex transport and environment activation have been removed. Legacy wire examples live only under test sources. A different model deployment would need its own review of audience terms, data handling, age-appropriate outputs, reliability and costs.

## Verification

Run Android JVM tests and lint, Ktor tests and PostgreSQL integration checks. Then test on a small phone with Arabic and English offline voice packs and with no voice installed. Check network interruption, repeated taps, account switching and return after closing the app. Before releasing either network action, verify the corresponding Android and Ktor versions together in an isolated environment. No test requires a provider key.
