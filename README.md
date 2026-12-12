<p align="center">
  <img src="assets/branding/logo.jpg" alt="Rtiqa — رتقاء" width="120">
</p>

<h1 align="center">Rtiqa Global | رتقاء</h1>

<p align="center"><strong>Learning without borders • تعليم يتجاوز الحدود</strong></p>

<p align="center">
  <a href="https://rtiqa.com">Website | الموقع الرسمي</a> ·
  <a href="https://github.com/rtiqaa">GitHub Organization | المؤسسة</a> ·
  <a href="#english">English</a> ·
  <a href="#arabic">العربية</a>
</p>

<p align="center">
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-Apache%202.0-blue.svg" alt="Apache License 2.0"></a>
  <img src="https://img.shields.io/badge/Platform-Android-3DDC84" alt="Android">
  <img src="https://img.shields.io/badge/Language-Kotlin-7F52FF" alt="Kotlin">
  <img src="https://img.shields.io/badge/Status-In%20development-orange" alt="In development">
</p>

<a id="english"></a>

## About Rtiqa Global

Rtiqa is an educational technology initiative originating in Yemen, with a global vision for making quality education more accessible. Rtiqa Global is its open-source Android project, intended to support learners and educators through engaging digital learning experiences.

Our mission is to help reduce barriers to learning, including in communities with limited connectivity and educational resources. We aim to build accessible, multilingual, responsible technology that respects users' privacy and supports meaningful learning.

**Project status:** In active development. This repository contains ongoing engineering work, not a statement of production readiness or a public release announcement.

### Project focus

- Accessible digital learning and educational content.
- Interactive lessons, quizzes and assessments.
- Arabic and English user experiences, including right-to-left design.
- Learning with limited connectivity through offline-capable components.
- A foundation for responsible, secure educational technology.

These are areas of development; availability and completeness vary by feature and revision.

### Technology

| Area | Technology |
| --- | --- |
| Mobile | Android, Kotlin, Jetpack Compose |
| Local data | Room, SQLite |
| Networking and asynchronous work | Retrofit, Kotlin Coroutines and Flow |
| Backend | Ktor |
| Build and verification | Gradle, GitHub Actions, Android Lint, CodeQL |

The repository uses a modular architecture with application, core and feature modules, plus a separate Ktor backend project. See the [architecture documentation](docs/ARCHITECTURE.md).

### Development and quality

- Review the [contribution guidelines](CONTRIBUTING.md) and [code of conduct](CODE_OF_CONDUCT.md).
- See the [development guide](docs/DEVELOPMENT.md) for project structure and setup. Confirm toolchain versions against the build configuration and the current CI workflow.
- Consult [GitHub Actions](https://github.com/rtiqaa/rtiqa-global/actions) for actual build, test and security-analysis results.
- Changes to build compatibility and expanded quality checks are tracked in [pull request #1](https://github.com/rtiqaa/rtiqa-global/pull/1).

A successful check on a development branch does not establish production readiness. Do not commit credentials, signing keys or personal data.

### Security, contributions and licensing

We welcome constructive feedback and contributions. Please use [GitHub Issues](https://github.com/rtiqaa/rtiqa-global/issues) for non-sensitive bug reports and suggestions. Report potential security vulnerabilities privately, following the [security policy](SECURITY.md).

The code in this repository is licensed under the [Apache License 2.0](LICENSE), subject to its terms and any applicable third-party notices. This license does not grant rights to use Rtiqa trademarks except as permitted by the license or separate authorization. It does not extend to other repositories or proprietary services.

### Sponsorship and partnerships

Rtiqa Global welcomes sponsorship inquiries now, during its development and foundation stage. Individuals, companies, educational institutions and public-benefit organizations can contact us to explore financial or in-kind support for eligible open-source development, testing, accessibility, localization and the infrastructure needed to advance the project.

**Interested in becoming an early sponsor?** Contact [sponsors@rtiqa.com](mailto:sponsors@rtiqa.com) to discuss the proposed contribution, its intended use, and a mutually agreed, legally compliant payment or support arrangement. No active payment platform, fiscal-hosting approval, charitable status or tax-deductibility is claimed.

| Contact | Address |
| --- | --- |
| General inquiries | [info@rtiqa.com](mailto:info@rtiqa.com) |
| Sponsorship inquiries | [sponsors@rtiqa.com](mailto:sponsors@rtiqa.com) |
| Official website | [rtiqa.com](https://rtiqa.com) |

---

<a id="arabic"></a>

<div dir="rtl">

## عن رتقاء العالمية

رتقاء مبادرة في مجال التكنولوجيا التعليمية انطلقت من اليمن برؤية عالمية تسعى إلى توسيع فرص الوصول إلى التعليم الجيد. ويُمثّل مشروع رتقاء العالمية تطبيق الأندرويد مفتوح المصدر، الذي يهدف إلى دعم المتعلمين والمعلمين من خلال تجارب تعليمية رقمية تفاعلية.

تتمثل رسالتنا في المساهمة في تقليل عوائق التعلم، خصوصًا في المجتمعات محدودة الاتصال بالإنترنت والموارد التعليمية. ونسعى إلى بناء تقنيات تعليمية ميسّرة ومتعددة اللغات ومسؤولة، تحترم خصوصية المستخدمين وتدعم التعلم الهادف.

**حالة المشروع:** قيد التطوير النشط. يحتوي المستودع على أعمال هندسية مستمرة، ولا يُعد إعلانًا عن جاهزية التشغيل الإنتاجي أو الإطلاق العام.

### مجالات المشروع

- التعليم الرقمي الميسّر والمحتوى التعليمي.
- الدروس التفاعلية والاختبارات والتقييمات.
- تجربة استخدام باللغتين العربية والإنجليزية، مع مراعاة اتجاه الكتابة من اليمين إلى اليسار.
- التعلم في ظروف الاتصال المحدود عبر مكونات تدعم العمل دون اتصال.
- بناء أساس لتقنيات تعليمية مسؤولة وآمنة.

هذه مجالات تطوير، ويختلف مدى توفرها واكتمالها باختلاف الميزة والإصدار.

### التقنيات

| المجال | التقنيات |
| --- | --- |
| تطبيق الجوال | Android وKotlin وJetpack Compose |
| البيانات المحلية | Room وSQLite |
| الشبكات والعمليات غير المتزامنة | Retrofit وKotlin Coroutines وFlow |
| الخادم الخلفي | Ktor |
| البناء والتحقق | Gradle وGitHub Actions وAndroid Lint وCodeQL |

يعتمد المستودع على بنية متعددة الوحدات، تشمل التطبيق والمكونات الأساسية والوظائف، إضافة إلى مشروع خادم Ktor مستقل. راجع [وثائق البنية الهندسية](docs/ARCHITECTURE.md).

### التطوير والجودة

- راجع [دليل المساهمة](CONTRIBUTING.md) و[مدونة السلوك](CODE_OF_CONDUCT.md).
- راجع [دليل التطوير](docs/DEVELOPMENT.md) لمعرفة بنية المشروع وإعداد بيئة العمل، وتحقق من إصدارات الأدوات في ملفات البناء ومسار التكامل المستمر الحالي.
- تابع [GitHub Actions](https://github.com/rtiqaa/rtiqa-global/actions) للاطلاع على نتائج البناء والاختبارات والتحليل الأمني الفعلية.
- تُتابع إصلاحات توافق أدوات البناء وتوسيع فحوص الجودة في [طلب السحب رقم 1](https://github.com/rtiqaa/rtiqa-global/pull/1).

نجاح فحص في أحد فروع التطوير لا يعني الجاهزية للإطلاق. يجب عدم رفع بيانات الاعتماد أو مفاتيح التوقيع أو البيانات الشخصية.

### الأمان والمساهمة والترخيص

نرحب بالملاحظات البنّاءة والمساهمات. يمكن استخدام [قسم المشكلات](https://github.com/rtiqaa/rtiqa-global/issues) للإبلاغ عن الأخطاء غير الحساسة وتقديم الاقتراحات. ويجب الإبلاغ عن الثغرات الأمنية بشكل خاص وفق [سياسة الأمان](SECURITY.md).

تخضع شيفرة هذا المستودع إلى [ترخيص Apache 2.0](LICENSE) وفق شروطه وأي إشعارات واجبة تخص الأطراف الثالثة. ولا يمنح الترخيص حقوق استخدام علامات رتقاء التجارية إلا في الحدود التي يسمح بها الترخيص أو بموجب إذن مستقل، ولا يمتد إلى المستودعات الأخرى أو الخدمات المملوكة الخاصة.

### الرعاية والشراكات

ترحب رتقاء العالمية باستفسارات الرعاية الآن، خلال مرحلة التأسيس والتطوير. وندعو الأفراد والشركات والمؤسسات التعليمية والمنظمات ذات النفع العام إلى التواصل لبحث تقديم الدعم المالي أو العيني للأعمال المؤهلة مفتوحة المصدر، والاختبارات، وإتاحة الاستخدام، والتعريب والترجمة، والبنية التحتية اللازمة لتطوير المشروع.

**هل ترغب في أن تكون من أوائل رعاة رتقاء؟** تواصل معنا عبر [sponsors@rtiqa.com](mailto:sponsors@rtiqa.com) لمناقشة المساهمة المقترحة وأوجه استخدامها وطريقة الدفع أو الدعم المتفق عليها والمتوافقة مع المتطلبات القانونية. ولا يعني هذا الإعلان وجود منصة دفع مفعلة أو موافقة على الاستضافة المالية أو صفة خيرية أو إعفاء ضريبي.

| التواصل | العنوان |
| --- | --- |
| الاستفسارات العامة | [info@rtiqa.com](mailto:info@rtiqa.com) |
| استفسارات الرعاية | [sponsors@rtiqa.com](mailto:sponsors@rtiqa.com) |
| الموقع الرسمي | [rtiqa.com](https://rtiqa.com) |

</div>

---

<p align="center">Rtiqa | رتقاء · <a href="https://rtiqa.com">rtiqa.com</a></p>
