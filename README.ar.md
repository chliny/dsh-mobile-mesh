<p align="center"><img src="assets/app-icon.svg" alt="شعار DSH Mobile Mesh" width="180"></p>
<h1 align="center">DSH Mobile Mesh</h1>
<p align="center"><a href="README.md">English</a> · <a href="README.zh-CN.md">中文</a> · <a href="README.hi.md">हिन्दी</a> · <a href="README.es.md">Español</a> · <a href="README.fr.md">Français</a> · <b>العربية</b> · <a href="README.bn.md">বাংলা</a> · <a href="README.pt.md">Português</a> · <a href="README.ru.md">Русский</a> · <a href="README.ur.md">اردو</a> · <a href="README.th.md">ไทย</a></p>

## الميزات

DSH Mobile Mesh هو تطبيق Android غير رسمي للتحكم عن بُعد في [DeepSeek Harness](https://github.com/deepseek-ai/deepseek-harness). يستمر تشغيل Agent وShell والملفات وworkspace على الخادم الذي ثُبّت عليه DeepSeek Harness.

- تصفح مساحات العمل والجلسات والسجل والردود المباشرة.
- عرض نتائج الأدوات وإرسال النصوص والصور والملفات.
- إدارة الأهداف والخطط والموافقات والأسئلة والمهام وسير العمل والوكلاء الفرعيين.
- تغيير النماذج والإعدادات والمهارات وتشغيل أوامر DeepSeek Harness.
- عند تفعيل إضافة **طلبات التغيير وأشجار العمل** على المضيف، افتح عرض التغييرات من رأس صفحة المحادثة، وقارن فرعًا أو إيداعات، وأضف إلى حقل الإدخال تعليقات على أسطر الفرق المحددة، وراجع طلبات التغيير المرتبطة، وابدأ جلسة في شجرة عمل جديدة.

### اتصال Mesh

يُشغّل التطبيق داخل Android شبكة ZeroTier/libzt أو Tailscale/tsnet بوضع userspace، ويحوّل واجهة HTTP/WebSocket الأصلية لـ DeepSeek Harness إلى الهاتف. لا يحتاج DeepSeek Harness إلى تغيير طريقة التشغيل أو تثبيت إضافة، ولا يلزم استخدام VPN على مستوى نظام Android. يمكن إضافة SSH إلى Direct أو ZeroTier أو Tailscale، مع إبقاء DeepSeek Harness مستمعاً على `127.0.0.1`.

![مسار اتصال DSH Mobile Mesh](assets/mesh-connection-ar.svg)

## الاستخدام

1. شغّل `dsh web` على الخادم.
2. قبل استخدام ZeroTier أو Tailscale، ثبّت وسجّل دخول العقدة المناسبة على الخادم الذي يعمل عليه DeepSeek Harness: ثبّت [ZeroTier](https://www.zerotier.com/download/) وانضم إلى الشبكة نفسها الموجودة في التطبيق، أو ثبّت [Tailscale](https://tailscale.com/docs/install) وسجّل الدخول إلى Tailnet نفسه.
3. نزّل APK من [GitHub Releases](https://github.com/sorsama/deepseek-harness-mobile/releases).
4. اختر Direct أو ZeroTier أو Tailscale؛ SSH طبقة اختيارية للطرق الثلاث.
5. أدخل رمز تشغيل DeepSeek Harness عند الطلب.

## الأمان

يمكن لـ DeepSeek Harness تنفيذ الأوامر وقراءة الملفات وكتابتها على المضيف. لا تعرض منفذاً غير محمي للإنترنت واحفظ الرموز ومفاتيح SSH وبيانات Mesh بأمان.

## التوافق وخط أساس البروتوكول

متوافق حالياً حتى DeepSeek Harness `v0.3.0-rc.4` (`9e7a095561`).

لا يفترض التطبيق القدرات من رقم الإصدار، بل يستكشف واجهات Host عند الاتصال ليقرر ما إذا كانت قدرة ما متاحة وأي جيل من الواجهة يُستخدم، ويظل يعمل مع إصدارات Host الأقدم.

نقل Harness 0.2.3 مسارات كتالوج النماذج وسطح المكتب الأصلي خارج مساحة الأسماء `session`؛ يطلب العميل المسار الجديد أولاً ولا يعود إلى الصياغة القديمة إلا عندما يستجيب Host بـ 404.

يعرض Harness 0.3.0 الجلسات ذات المنشأ `rewind` كجلسات عادية، وينشر `agentPresetSelectable` ليتبع اختيار الإعداد المسبق قاعدة Host نفسها، ويتيح إعادة طرفية إلى الوكيل.

أضاف Harness 0.3.0-rc.2 مهلاً بيد Host للأسئلة الحاجبة (معرّف `timeout` في الطلب، يُرصد عبر `userQuestions/watchTimeout` ويُلغى بـ `userQuestions/holdTimeout`)، ونقل إنشاء المحادثات الجانبية من `session/fork` إلى إضافة `sidechat` منفصلة.

يعمل التطبيق مع كلا جيلي حزمة `client-ui-exec-host` الاختيارية. يسمح Host حتى 0.3.0-rc.3 لجلسة جديدة باختيار مضيف تنفيذ مسجَّل لاستدعاءات أدواتها. بدءاً من 0.3.0-rc.4 أصبح الخيار مبنياً على مساحة العمل: اختيار مجلد على مضيف ينشئ مساحة العمل البعيدة هناك، ويبدأ الجلسة فيها، ثم يُعرض المضيف الثابت للقراءة فقط. يتولى Host اتصال SSH والخدمة البعيدة، وHost الذي لا يفعّل الحزمة يخفي الخيار فقط.

تعرض صفحة إدارة الإضافات أيضاً الموصلات الرسمية، وعندما يفعّل Host إضافة Connectors التجريبية تدير خوادم MCP المخصصة وتستوردها من الأدوات الأخرى وتعرض حسابات الموصلات؛ تُفتح صفحات التفويض داخل التطبيق عبر نفس وكيل Host Web، وتُخفى المداخل عندما لا يوفر Host هذه الخدمات.

عندما يفعّل Host الإضافة الرسمية `@deepseek-ai/dsh-timeline`، يقرأ التطبيق إسقاط الجلسة `timeline` الخاص بها: يظهر مدخل «الخط الزمني» بجوار «المحادثة» و«المسار»، ويظهر شريط التقدم المجزأ لشجرة المهام النشطة عائمًا فوق مربع الإدخال. ويبقى كلاهما مخفيًا حين لا ينشر Host هذا الإسقاط.

تظهر الإعدادات خيار الاتصال عن بُعد عندما يضمّن المضيف إضافة `remoteConnection`: يعرض التطبيق عنوان الوصول مع رابط تسجيل الدخول الذي يحمل token، وتسجيل الدخول برمز QR، والموافقة على طلبات الاقتران، وإدارة الأجهزة؛ ويظهر المضيف الذي لا يضم الإضافة الميزة على أنها غير متاحة. عند الاتصال وقبل فتح صفحة الويب المدمجة يقرأ التطبيق `remoteConnection/loginUrl` لتحديث token الإطلاق المحفوظ، لذلك تُفتح صفحة الويب دائمًا بـ token الحالي؛ ويستمر المضيفون الأقدم في استخدام token المحفوظ. يمكن لاتصال التطبيق نفسه تسجيل الدخول باستخدام token الإطلاق أو رمز اقتران يوافق عليه المالك أو رمز QR لتسجيل الدخول بعد مسحه.

## المراجع

- [DeepSeek Harness](https://github.com/deepseek-ai/deepseek-harness)
- [OpenCode Mobile Mesh](https://github.com/chliny/opencode-mobile-mesh)
- [DeepSeek Harness Mobile](https://github.com/sorsama/deepseek-harness-mobile)

## الترخيص

[MIT License](LICENSE). جميع العلامات التجارية تخص أصحابها.
