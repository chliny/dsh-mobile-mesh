<p align="center"><img src="assets/app-icon.svg" alt="DSH Mobile Mesh logo" width="180"></p>
<h1 align="center">DSH Mobile Mesh</h1>
<p align="center"><a href="README.md">English</a> · <a href="README.zh-CN.md">中文</a> · <b>हिन्दी</b> · <a href="README.es.md">Español</a> · <a href="README.fr.md">Français</a> · <a href="README.ar.md">العربية</a> · <a href="README.bn.md">বাংলা</a> · <a href="README.pt.md">Português</a> · <a href="README.ru.md">Русский</a> · <a href="README.ur.md">اردو</a> · <a href="README.th.md">ไทย</a></p>

## सुविधाएँ

DSH Mobile Mesh, [DeepSeek Harness](https://github.com/deepseek-ai/deepseek-harness) के लिए एक अनौपचारिक Android रिमोट है। Agent, Shell, फ़ाइलें और workspace उसी सर्वर पर चलते हैं जहाँ DeepSeek Harness स्थापित है।

- Workspace, sessions, इतिहास और live replies देखें।
- Tool परिणाम देखें और text, images या files भेजें।
- Goals, plans, approvals, questions, jobs, workflows और subagents संभालें।
- Models, presets और skills बदलें तथा DeepSeek Harness slash commands चलाएँ।
- Host पर **परिवर्तन अनुरोध और वर्कट्री** प्लगइन सक्षम होने पर, चैट पृष्ठ के शीर्ष से बदलाव दृश्य खोलें, किसी ब्रांच या कमिट की तुलना करें, diff की सटीक पंक्तियों पर टिप्पणी इनपुट में जोड़ें, बँधे हुए परिवर्तन अनुरोध देखें, और नई वर्कट्री में सेशन शुरू करें।

### Mesh कनेक्शन

App Android में ZeroTier/libzt या Tailscale/tsnet userspace नेटवर्क अंतर्निर्मित रूप से चलाता है और DeepSeek Harness के native HTTP/WebSocket interface को फोन तक forward करता है। DeepSeek Harness के launch mode में बदलाव या plugin की आवश्यकता नहीं है और Android system VPN भी आवश्यक नहीं है। Direct, ZeroTier और Tailscale तीनों पर SSH forwarding जोड़ी जा सकती है, जिससे DeepSeek Harness `127.0.0.1` पर सुनता रह सकता है।

![DSH Mobile Mesh connection flow](assets/mesh-connection-hi.svg)

## उपयोग

1. सर्वर पर `dsh web` चलाएँ।
2. ZeroTier या Tailscale उपयोग करने से पहले DeepSeek Harness वाले सर्वर पर संबंधित node install और sign in करें: [ZeroTier](https://www.zerotier.com/download/) को install करके App वाले network से जुड़ें, या [Tailscale](https://tailscale.com/docs/install) install करके उसी Tailnet में sign in करें।
3. नवीनतम APK [GitHub Releases](https://github.com/sorsama/deepseek-harness-mobile/releases) से डाउनलोड करें।
4. Direct, ZeroTier या Tailscale चुनें; SSH इन तीनों के ऊपर वैकल्पिक layer है।
5. App के निर्देश पर DeepSeek Harness launch token भरें।

## सुरक्षा

DeepSeek Harness host पर commands चला और files पढ़/लिख सकता है। Unprotected port को public internet पर न रखें और token, SSH keys तथा Mesh identity सुरक्षित रखें।

## संगतता और प्रोटोकॉल baseline

वर्तमान में DeepSeek Harness `v0.4.0-alpha.1` (`e018ed8b99`) तक संगतता है।

Harness 0.4.0-alpha.1 सहेजे गए वर्कस्पेस एनवायरनमेंट (`workspace/updateEnvironment`, `workspace/checkResources` और follow के environment फ्रेम), `session/resumeQueue`, निर्देशिका वाला follow हेडर, नए सत्र के worktree के लिए अलग `worktreeUi` नेमस्पेस, `agentPresets/label`, वैकल्पिक जॉब विवरण, शेड्यूल कार्यों के Workspace लक्ष्य और मॉडल कैटलॉग में सहायक मॉडल विकल्प जोड़ता है। ऐप workspace फ़ोल्डर संपादित करता है और सहायक मॉडल विकल्प तभी दिखाता है जब `workspace/follow` और `models/catalog` ये आकार प्रकाशित करें; अन्यथा पुराने Host केवल नाम बदलना रखते हैं, सहायक अनुभाग छिपाते हैं, और `worktreeUi/follow` के अनुपस्थित बताए जाने पर पुरानी `forgePanel` worktree विधियाँ उपयोग करते हैं। कतार फिर से शुरू करना उपयोगकर्ता-चालित कार्रवाई है; रूट न होने पर उत्परिवर्तन से जाँच किए बिना असमर्थ बताया जाता है। शेड्यूल कार्य Host द्वारा लौटाया Workspace दिखाते हैं, पर सुरक्षित capability probe के बिना नया `workspaceId` नहीं भेजते; environment घटनाएँ ट्रांसक्रिप्ट में नहीं दिखतीं।

सेटिंग्स → Webhooks पृष्ठ Host द्वारा उपलब्ध `@deepseek-ai/dsh-webhook-github` अनुकूलकों को प्रबंधित करता है: प्रकाशित कॉन्फ़िगरेशन संपादित करता है, प्रबंधित प्रोफ़ाइल प्रविष्टियाँ चालू/बंद करता है, और Host क्रेडेंशियल API से प्रत्येक अनुकूलक का साइनिंग क्रेडेंशियल सहेजता या हटाता है। Webhook नियम Host प्रोफ़ाइल के मॉड्यूल ही रहते हैं क्योंकि Harness नियम CRUD या डिलीवरी इतिहास API उपलब्ध नहीं कराता।

ऐप version number से capabilities नहीं मान लेता; कनेक्शन पर यह Host के interfaces की जाँच करके तय करता है कि कोई capability उपलब्ध है या नहीं और किस पीढ़ी का interface इस्तेमाल करना है, और पुराने Host के साथ भी काम करता रहता है।

Harness 0.2.3 ने मॉडल कैटलॉग और नेटिव डेस्कटॉप के रूट `session` नेमस्पेस से बाहर कर दिए; क्लाइंट पहले नया रूट पूछता है और केवल तब पुराने रूप पर लौटता है जब Host 404 का उत्तर देता है।

Harness 0.3.0 `rewind` मूल के सत्रों को सामान्य सत्रों की तरह सूचीबद्ध करता है, `agentPresetSelectable` प्रकाशित करता है ताकि प्रीसेट चयन Host के अपने नियम का पालन करे, और टर्मिनल को एजेंट को वापस देने की सुविधा देता है।

Harness 0.3.0-rc.2 ने ब्लॉकिंग प्रश्नों में Host की अपनी समय-सीमा जोड़ी (अनुरोध पर `timeout` हैंडल, `userQuestions/watchTimeout` से अवलोकित और `userQuestions/holdTimeout` से निष्क्रिय), और साइड बातचीत बनाने को `session/fork` से निकाल कर अलग `sidechat` प्लगइन में ले गया।

ऐप वैकल्पिक `client-ui-exec-host` बंडल की दोनों पीढ़ियों के साथ काम करता है। 0.3.0-rc.3 तक का Host नए सत्र को उसके टूल कॉल के लिए पंजीकृत निष्पादन होस्ट चुनने देता है। 0.3.0-rc.4 से विकल्प कार्यक्षेत्र-आधारित है: होस्ट पर कोई डिरेक्टरी चुनने पर वहाँ दूरस्थ कार्यक्षेत्र बनता है, सत्र उसी में शुरू होता है, और तय होस्ट बाद में केवल पढ़ने के लिए दिखता है। SSH कनेक्शन और दूरस्थ डेमन Host की ज़िम्मेदारी है, और बंडल के बिना Host केवल यह विकल्प छिपा देता है।

प्लगइन प्रबंधक आधिकारिक कनेक्टर भी सूचीबद्ध करता है और Host के प्रयोगात्मक Connectors बंडल सक्षम होने पर कस्टम MCP सर्वर प्रबंधित करता है, अन्य उपकरणों से आयात करता है और कनेक्टर खाते दिखाता है; प्राधिकरण पृष्ठ उसी Host Web प्रॉक्सी से ऐप में खुलते हैं, और Host द्वारा ये सेवाएँ न होने पर प्रविष्टियाँ छिपा दी जाती हैं।

Host जब आधिकारिक `@deepseek-ai/dsh-timeline` प्लगइन सक्षम करता है, तब ऐप उसका `timeline` सत्र प्रोजेक्शन पढ़ता है: «चैट» और «ट्रेजेक्टरी» के पास «टाइमलाइन» प्रविष्टि दिखती है, और सक्रिय कार्य वृक्ष की खंडित प्रगति पट्टी इनपुट बॉक्स के ऊपर तैरती है। Host जब तक यह प्रोजेक्शन प्रकाशित नहीं करता, दोनों छिपे रहते हैं।

सेटिंग में रिमोट कनेक्शन तब दिखता है जब Host `remoteConnection` प्लगइन रखता है: ऐप token वाले लॉगिन लिंक सहित एक्सेस पता, QR लॉगिन, पेयरिंग स्वीकृति और डिवाइस प्रबंधन को दोहराता है; प्लगइन रहित Host इस सुविधा को अनुपलब्ध दिखाता है। कनेक्शन के समय और अंतर्निहित Web पृष्ठ खोलने से पहले ऐप सहेजे गए लॉन्च token को ताज़ा करने के लिए `remoteConnection/loginUrl` पढ़ता है, ताकि Web हमेशा वर्तमान token के साथ खुले; पुराने Host सहेजे गए token का उपयोग जारी रखते हैं। ऐप का अपना कनेक्शन लॉन्च token, मालिक द्वारा स्वीकृत पेयरिंग कोड, या स्कैन किए गए लॉगिन QR कोड से साइन इन कर सकता है।

प्लगइन पृष्ठ की अंतर्निहित प्लगइन सेटिंग में अब «कंप्यूटर का उपयोग» आइटम शामिल है जब Host उसकी `ui-cua` प्रविष्टि देता है, सक्षम करने और प्राथमिकता के स्विच के साथ; सबएजेंट का डिफ़ॉल्ट मॉडल मार्ग; और प्रति-क्षमता बिलिंग के साथ वेब खोज और प्राप्ति प्रदाता चयनकर्ता। प्रदाता सूची के बिना Host पुराना API-मोड खोज स्विच रखते हैं। बंडल सेटिंग समर्थित प्लगइन पृष्ठ भी दिखाती हैं: टाइमलाइन सेटिंग, Forge की worktree और GitHub/GitLab होस्ट सूचियाँ, रीज़निंग अनुवाद प्रदाता चयन, वॉइस-इनपुट की सेवा/भाषा/तैयारी नियंत्रण, और ज़ोर से पढ़ने की आवाज़ चयन। प्रत्येक अनुभाग तब तक छिपा रहता है जब तक Host उसका सेटिंग namespace या Remote न दे। ऐप अभी «कंप्यूटर का उपयोग» का नेटिव अनुमति पैनल, वॉइस-इनपुट माइक्रोफ़ोन सेटअप, ज़ोर से पढ़ने का ऑडिशन, IM बॉट पृष्ठ या डेवलपर Inspector पंक्ति का समर्थन नहीं करता।

## संदर्भ

- [DeepSeek Harness](https://github.com/deepseek-ai/deepseek-harness)
- [OpenCode Mobile Mesh](https://github.com/chliny/opencode-mobile-mesh)
- [DeepSeek Harness Mobile](https://github.com/sorsama/deepseek-harness-mobile)

## लाइसेंस

[MIT License](LICENSE)। DeepSeek Harness और उसकी branding उनके संबंधित मालिकों की संपत्ति हैं।
