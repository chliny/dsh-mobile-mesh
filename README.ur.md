<p align="center"><img src="assets/app-icon.svg" alt="DSH Mobile Mesh logo" width="180"></p>
<h1 align="center">DSH Mobile Mesh</h1>
<p align="center"><a href="README.md">English</a> · <a href="README.zh-CN.md">中文</a> · <a href="README.hi.md">हिन्दी</a> · <a href="README.es.md">Español</a> · <a href="README.fr.md">Français</a> · <a href="README.ar.md">العربية</a> · <a href="README.bn.md">বাংলা</a> · <a href="README.pt.md">Português</a> · <a href="README.ru.md">Русский</a> · <b>اردو</b> · <a href="README.th.md">ไทย</a></p>

## خصوصیات

DSH Mobile Mesh، [DeepSeek Harness](https://github.com/deepseek-ai/deepseek-harness) کے لیے ایک غیر سرکاری Android ریموٹ ہے۔ Agent، Shell، فائلیں اور workspace اسی سرور پر چلتے ہیں جہاں DeepSeek Harness نصب ہے۔

- Workspaces، sessions، history اور live replies دیکھیں۔
- Tool نتائج دیکھیں اور text، images اور files بھیجیں۔
- Goals، plans، approvals، questions، jobs، workflows اور subagents سنبھالیں۔
- Models، presets اور skills تبدیل کریں اور DeepSeek Harness slash commands چلائیں۔
- Host پر **تبدیلی کی درخواستیں اور ورک ٹری** پلگ ان فعال ہونے پر، چیٹ صفحے کے اوپر سے تبدیلیوں کا منظر کھولیں، کسی برانچ یا کمٹ کا موازنہ کریں، diff کی مخصوص سطروں پر تبصرہ ان پٹ میں شامل کریں، منسلک تبدیلی کی درخواستیں دیکھیں، اور نئے ورک ٹری میں سیشن شروع کریں۔

### Mesh کنکشن

ایپ Android میں ZeroTier/libzt یا Tailscale/tsnet userspace network بلٹ اِن چلاتی ہے اور DeepSeek Harness کے native HTTP/WebSocket interface کو فون پر forward کرتی ہے۔ DeepSeek Harness کے launch mode میں تبدیلی یا plugin کی ضرورت نہیں، اور Android system VPN بھی ضروری نہیں۔ SSH کو Direct، ZeroTier یا Tailscale تینوں کے ساتھ شامل کیا جا سکتا ہے، جس سے DeepSeek Harness `127.0.0.1` پر سن سکتا ہے۔

![DSH Mobile Mesh connection flow](assets/mesh-connection-ur.svg)

## استعمال

1. سرور پر `dsh web` چلائیں۔
2. ZeroTier یا Tailscale استعمال کرنے سے پہلے DeepSeek Harness والے سرور پر متعلقہ node انسٹال اور sign in کریں: [ZeroTier](https://www.zerotier.com/download/) انسٹال کرکے App والے network سے جڑیں، یا [Tailscale](https://tailscale.com/docs/install) انسٹال کرکے اسی Tailnet میں sign in کریں۔
3. [GitHub Releases](https://github.com/sorsama/deepseek-harness-mobile/releases) سے APK ڈاؤن لوڈ کریں۔
4. Direct، ZeroTier یا Tailscale منتخب کریں؛ SSH تینوں کے لیے اختیاری layer ہے۔
5. ضرورت پر DeepSeek Harness launch token درج کریں۔

## سیکیورٹی

DeepSeek Harness host پر commands چلا اور files پڑھ یا لکھ سکتا ہے۔ غیر محفوظ port کو public internet پر نہ کھولیں اور tokens، SSH keys اور Mesh identity محفوظ رکھیں۔

## مطابقت اور پروٹوکول baseline

فی الوقت DeepSeek Harness `v0.4.0-alpha.1` (`e018ed8b99`) تک مطابقت ہے۔

Harness 0.4.0-alpha.1 محفوظ ورک اسپیس ماحول (`workspace/updateEnvironment`، `workspace/checkResources` اور follow کے environment فریمز)، `session/resumeQueue`، ڈائریکٹری والا follow ہیڈر، نئے سیشن کے worktree کے لیے الگ `worktreeUi` نام کی جگہ، `agentPresets/label`، اختیاری جاب تفصیلات، شیڈول کاموں کے Workspace اہداف اور ماڈل کیٹلاگ میں معاون ماڈل ترجیحات شامل کرتا ہے۔ ایپ ورک اسپیس فولڈرز میں ترمیم کرتی ہے اور معاون ماڈل کے اختیارات صرف اس وقت دکھاتی ہے جب `workspace/follow` اور `models/catalog` یہ شکلیں فراہم کریں؛ ورنہ پرانے Host صرف نام کی تبدیلی رکھتے ہیں، معاون ماڈل حصہ چھپاتے ہیں، اور `worktreeUi/follow` کے غائب بتائے جانے پر پرانے `forgePanel` worktree طریقے استعمال کرتے ہیں۔ قطار دوبارہ شروع کرنا صارف کا اقدام ہے؛ راستہ نہ ہونے پر تبدیلی کے ذریعے جانچے بغیر غیر معاون بتایا جاتا ہے۔ شیڈول کام Host کا واپس کردہ Workspace دکھاتے ہیں مگر محفوظ capability probe کے بغیر نیا `workspaceId` نہیں بھیجتے؛ environment واقعات ٹرانسکرپٹ میں نہیں دکھتے۔

ترتیبات → Webhooks صفحہ Host کی فراہم کردہ `@deepseek-ai/dsh-webhook-github` اڈاپٹرز کا انتظام کرتا ہے: شائع شدہ ترتیب میں ترمیم، منظم پروفائل اندراجات کو فعال/غیر فعال کرنا، اور Host credential API کے ذریعے ہر اڈاپٹر کا دستخطی کریڈینشل محفوظ یا صاف کرنا۔ Webhook قواعد Host پروفائل کے ماڈیولز ہی رہتے ہیں کیونکہ Harness قواعد CRUD یا ڈیلیوری تاریخ کا API فراہم نہیں کرتا۔

ایپ version number سے capabilities فرض نہیں کرتی، بلکہ کنکشن پر Host کے interfaces کی جانچ کر کے طے کرتی ہے کہ کوئی capability دستیاب ہے یا نہیں اور کون سی نسل کا interface استعمال کرنا ہے، اور پرانے Host کے ساتھ بھی کام کرتی رہتی ہے۔

Harness 0.2.3 نے ماڈل کیٹلاگ اور نیٹو ڈیسک ٹاپ کے روٹس کو `session` نام اسپیس سے باہر منتقل کر دیا؛ کلائنٹ پہلے نیا روٹ طلب کرتا ہے اور صرف اسی صورت میں پرانے انداز پر واپس جاتا ہے جب Host 404 واپس کرے۔

Harness 0.3.0 `rewind` اصل کے سیشنز کو عام سیشنز کی طرح دکھاتا ہے، `agentPresetSelectable` شائع کرتا ہے تاکہ پریسیٹ کا انتخاب Host کے اپنے قاعدے کے مطابق ہو، اور ٹرمینل ایجنٹ کو واپس دینے کی سہولت دیتا ہے۔

Harness 0.3.0-rc.2 نے بلاکنگ سوالات کے لیے Host کی ملکیت والی مدت شامل کی (درخواست پر `timeout` ہینڈل، `userQuestions/watchTimeout` سے مشاہدہ اور `userQuestions/holdTimeout` سے غیر فعال)، اور سائیڈ گفتگو کی تخلیق کو `session/fork` سے نکال کر الگ `sidechat` پلگ ان میں منتقل کیا۔

ایپ اختیاری `client-ui-exec-host` بنڈل کی دونوں نسلوں کے ساتھ کام کرتی ہے۔ 0.3.0-rc.3 تک Host نئے سیشن کو اس کی ٹول کالز کے لیے رجسٹرڈ ایگزیکیوشن ہوسٹ منتخب کرنے دیتا ہے۔ 0.3.0-rc.4 سے یہ آپشن ورک اسپیس پر مبنی ہے: ہوسٹ پر کوئی ڈائریکٹری منتخب کرنے سے وہاں ریموٹ ورک اسپیس بنتی ہے، سیشن اسی میں شروع ہوتا ہے، اور مقرر ہوسٹ بعد میں صرف پڑھنے کے لیے دکھایا جاتا ہے۔ SSH کنکشن اور دور دراز ڈیمن Host کے ذمے ہیں، اور بنڈل کے بغیر Host صرف یہ آپشن چھپا دیتا ہے۔

پلگ ان مینیجر سرکاری کنیکٹرز بھی دکھاتا ہے اور جب Host تجرباتی Connectors بنڈل فعال کرے تو کسٹم MCP سرورز کا انتظام، دیگر ٹولز سے درآمد اور کنیکٹر اکاؤنٹس دکھاتا ہے؛ اجازت کے صفحات اسی Host Web پراکسی کے ذریعے ایپ میں کھلتے ہیں، اور جب Host یہ خدمات فراہم نہ کرے تو اندراجات چھپا دیے جاتے ہیں۔

جب Host سرکاری `@deepseek-ai/dsh-timeline` پلگ ان فعال کرتا ہے تو ایپ اس کا `timeline` سیشن پروجیکشن پڑھتی ہے: «چیٹ» اور «ٹریجیکٹری» کے ساتھ «ٹائم لائن» اندراج دکھائی دیتا ہے، اور فعال ٹاسک ٹری کا منقسم پیش رفت بار ان پٹ باکس کے اوپر تیرتا ہے۔ جب تک Host یہ پروجیکشن شائع نہ کرے دونوں چھپے رہتے ہیں۔

سیٹنگز میں ریموٹ کنکشن تب ظاہر ہوتا ہے جب Host `remoteConnection` پلگ ان رکھتا ہے: ایپ token والے لاگ ان لنک کے ساتھ رسائی کا پتہ، QR لاگ ان، پیئرنگ منظوری اور ڈیوائس مینجمنٹ دکھاتی ہے؛ پلگ ان کے بغیر Host اس خصوصیت کو دستیاب نہیں دکھاتا۔ کنکشن کے وقت اور اندرونی Web صفحہ کھولنے سے پہلے ایپ محفوظ لانچ token تازہ کرنے کے لیے `remoteConnection/loginUrl` پڑھتی ہے، تاکہ Web ہمیشہ موجودہ token کے ساتھ کھلے؛ پرانے Host محفوظ token استعمال کرتے رہتے ہیں۔ ایپ کا اپنا کنکشن لانچ token، مالک کی منظور کردہ پیئرنگ کوڈ، یا اسکین کردہ لاگ ان QR کوڈ سے سائن ان کر سکتا ہے۔

پلگ انز صفحے کی بلٹ ان پلگ ان ترتیبات میں اب «کمپیوٹر کا استعمال» آئٹم شامل ہے جب Host اس کا `ui-cua` اندراج فراہم کرے، فعال کرنے اور ترجیحات کے سوئچ کے ساتھ؛ سب ایجنٹ کا ڈیفالٹ ماڈل روٹ؛ اور فی صلاحیت بلنگ کے ساتھ ویب تلاش اور حصول کے فراہم کنندہ کا انتخاب۔ فراہم کنندگان کی فہرست کے بغیر Host پرانے API موڈ تلاش سوئچ کو برقرار رکھتے ہیں۔ بنڈل ترتیبات معاون پلگ ان صفحات بھی دکھاتی ہیں: ٹائم لائن ترتیبات، Forge کی worktree اور GitHub/GitLab ہوسٹ فہرستیں، استدلال ترجمے کا فراہم کنندہ انتخاب، وائس ان پٹ کی سروس/زبان/تیاری کے کنٹرول، اور بلند آواز میں پڑھنے کی آواز کا انتخاب۔ ہر حصہ اس وقت تک چھپا رہتا ہے جب تک Host اس کا سیٹنگ namespace یا Remote فراہم نہ کرے۔ ایپ فی الحال «کمپیوٹر کا استعمال» کا مقامی اجازت پینل، وائس ان پٹ مائیکروفون سیٹ اپ، بلند آواز میں پڑھنے کا آڈیشن، IM بوٹ صفحہ یا ڈویلپر Inspector قطار سپورٹ نہیں کرتی۔

## حوالہ جات

- [DeepSeek Harness](https://github.com/deepseek-ai/deepseek-harness)
- [OpenCode Mobile Mesh](https://github.com/chliny/opencode-mobile-mesh)
- [DeepSeek Harness Mobile](https://github.com/sorsama/deepseek-harness-mobile)

## لائسنس

[MIT License](LICENSE)۔ DeepSeek Harness اور اس کی branding متعلقہ مالکان کی ملکیت ہیں۔
