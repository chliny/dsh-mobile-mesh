<p align="center"><img src="assets/app-icon.svg" alt="DSH Mobile Mesh logo" width="180"></p>
<h1 align="center">DSH Mobile Mesh</h1>
<p align="center"><a href="README.md">English</a> · <a href="README.zh-CN.md">中文</a> · <a href="README.hi.md">हिन्दी</a> · <a href="README.es.md">Español</a> · <a href="README.fr.md">Français</a> · <a href="README.ar.md">العربية</a> · <b>বাংলা</b> · <a href="README.pt.md">Português</a> · <a href="README.ru.md">Русский</a> · <a href="README.ur.md">اردو</a> · <a href="README.th.md">ไทย</a></p>

## বৈশিষ্ট্য

DSH Mobile Mesh হলো [DeepSeek Harness](https://github.com/deepseek-ai/deepseek-harness)-এর জন্য একটি অনানুষ্ঠানিক Android রিমোট। Agent, Shell, ফাইল এবং workspace DeepSeek Harness চালানো সার্ভারেই থাকে।

- Workspace, session, history এবং live reply দেখুন।
- Tool ফলাফল দেখুন এবং text, image ও file পাঠান।
- Goal, plan, approval, question, job, workflow ও subagent পরিচালনা করুন।
- Model, preset ও skill বদলান এবং DeepSeek Harness slash command চালান।
- Host-এ **পরিবর্তন অনুরোধ ও ওয়ার্কট্রি** প্লাগইন সক্রিয় থাকলে, চ্যাট পৃষ্ঠার শীর্ষ থেকে পরিবর্তন ভিউ খুলুন, একটি ব্রাঞ্চ বা কমিট তুলনা করুন, diff-এর নির্দিষ্ট লাইনে মন্তব্য ইনপুটে যোগ করুন, সংযুক্ত পরিবর্তন অনুরোধ দেখুন, এবং নতুন ওয়ার্কট্রিতে একটি সেশন শুরু করুন।

### Mesh সংযোগ

অ্যাপটি Android-এ বিল্ট-ইনভাবে ZeroTier/libzt অথবা Tailscale/tsnet userspace network চালিয়ে DeepSeek Harness-এর native HTTP/WebSocket interface ফোনে forward করে। DeepSeek Harness-এর launch mode বদলানো বা plugin ইনস্টল করা লাগে না, Android system VPN-ও প্রয়োজন হয় না। Direct, ZeroTier এবং Tailscale—তিনটির উপরই SSH forwarding যোগ করা যায়, ফলে DeepSeek Harness `127.0.0.1`-এ listen করতে পারে।

![DSH Mobile Mesh connection flow](assets/mesh-connection-bn.svg)

## ব্যবহার

1. সার্ভারে `dsh web` চালান।
2. ZeroTier বা Tailscale ব্যবহারের আগে DeepSeek Harness চলা সার্ভারে সংশ্লিষ্ট node install ও sign in করুন: [ZeroTier](https://www.zerotier.com/download/) install করে App-এর একই network-এ যোগ দিন, অথবা [Tailscale](https://tailscale.com/docs/install) install করে একই Tailnet-এ sign in করুন।
3. [GitHub Releases](https://github.com/sorsama/deepseek-harness-mobile/releases) থেকে APK নিন।
4. Direct, ZeroTier অথবা Tailscale বেছে নিন; SSH তিনটির জন্যই ঐচ্ছিক layer।
5. চাইলে DeepSeek Harness launch token দিন।

## নিরাপত্তা

DeepSeek Harness host-এ command চালাতে এবং file পড়তে বা লিখতে পারে। সুরক্ষাহীন port public internet-এ প্রকাশ করবেন না এবং token, SSH key ও Mesh identity সুরক্ষিত রাখুন।

## সামঞ্জস্য ও প্রোটোকল বেসলাইন

বর্তমানে DeepSeek Harness `v0.4.0-alpha.1` (`e018ed8b99`) পর্যন্ত সামঞ্জস্য রয়েছে।

Harness 0.4.0-alpha.1 সংরক্ষিত ওয়ার্কস্পেস এনভায়রনমেন্ট (`workspace/updateEnvironment`, `workspace/checkResources` ও follow-এর environment ফ্রেম), `session/resumeQueue`, ডিরেক্টরি বহনকারী follow হেডার, নতুন সেশনের worktree-এর জন্য আলাদা `worktreeUi` নেমস্পেস, `agentPresets/label`, ঐচ্ছিক জব বিবরণ, শিডিউল কাজের Workspace লক্ষ্য এবং মডেল ক্যাটালগে সহায়ক মডেল পছন্দ যোগ করে। অ্যাপ workspace ফোল্ডার সম্পাদনা করে এবং সহায়ক মডেলের বিকল্প দেখায় শুধু তখনই যখন `workspace/follow` ও `models/catalog` এসব আকার প্রকাশ করে; নাহলে পুরোনো Host শুধু নাম পরিবর্তন রাখে, সহায়ক বিভাগ লুকায় এবং `worktreeUi/follow` অনুপস্থিত জানালে পুরোনো `forgePanel` worktree পদ্ধতি ব্যবহার করে। কিউ পুনরায় শুরু করা ব্যবহারকারীর চালানো কাজ; রুট না থাকলে মিউটেশন দিয়ে পরীক্ষা না করে অসমর্থিত হিসেবে জানানো হয়। শিডিউল কাজ Host-এর ফেরত দেওয়া Workspace দেখায়, কিন্তু নিরাপদ capability probe ছাড়া নতুন `workspaceId` পাঠায় না; environment ঘটনা ট্রান্সক্রিপ্টে দেখানো হয় না।

সেটিংস → Webhooks পৃষ্ঠা Host-এর প্রকাশ করা `@deepseek-ai/dsh-webhook-github` অ্যাডাপ্টার পরিচালনা করে: প্রকাশিত কনফিগারেশন সম্পাদনা, পরিচালিত প্রোফাইলের এন্ট্রি চালু/বন্ধ এবং Host credential API দিয়ে সাইনিং ক্রেডেনশিয়াল সংরক্ষণ বা মুছে ফেলা। Webhook নিয়মগুলো Host প্রোফাইলের মডিউলই থাকে, কারণ Harness নিয়ম CRUD বা ডেলিভারি-ইতিহাস API দেয় না।

অ্যাপ version number থেকে capability ধরে নেয় না; সংযোগের সময় এটি Host-এর interface পরীক্ষা করে ঠিক করে কোনো capability পাওয়া যায় কি না এবং কোন প্রজন্মের interface ব্যবহার করতে হবে, আর পুরোনো Host-এর সঙ্গেও কাজ চালিয়ে যায়।

Harness 0.2.3 মডেল ক্যাটালগ এবং নেটিভ ডেস্কটপের রুটগুলি `session` নেমস্পেস থেকে সরিয়ে নিয়েছে; ক্লায়েন্ট আগে নতুন রুটটি অনুরোধ করে এবং কেবল Host 404 ফেরত দিলে পুরনো রূপে ফিরে যায়।

Harness 0.3.0 `rewind` উৎসের সেশনগুলো সাধারণ সেশনের মতো তালিকাভুক্ত করে, `agentPresetSelectable` প্রকাশ করে যাতে preset নির্বাচন Host-এর নিজের নিয়ম অনুসরণ করে, এবং টার্মিনাল এজেন্টকে ফিরিয়ে দেওয়ার সুযোগ দেয়।

Harness 0.3.0-rc.2 ব্লকিং প্রশ্নে Host-এর মালিকানাধীন সময়সীমা যোগ করেছে (অনুরোধে `timeout` হ্যান্ডেল, `userQuestions/watchTimeout` দিয়ে পর্যবেক্ষণ এবং `userQuestions/holdTimeout` দিয়ে নিষ্ক্রিয়), আর সাইড কথোপকথন তৈরিকে `session/fork` থেকে সরিয়ে আলাদা `sidechat` প্লাগইনে নিয়েছে।

অ্যাপটি ঐচ্ছিক `client-ui-exec-host` বান্ডেলের উভয় প্রজন্মের সাথে কাজ করে। 0.3.0-rc.3 পর্যন্ত Host নতুন সেশনকে তার টুল কলের জন্য নিবন্ধিত এক্সিকিউশন হোস্ট বেছে নিতে দেয়। 0.3.0-rc.4 থেকে অপশনটি ওয়ার্কস্পেসভিত্তিক: হোস্টে একটি ডিরেক্টরি বেছে নিলে সেখানে রিমোট ওয়ার্কস্পেস তৈরি হয়, সেশনটি সেখানে শুরু হয়, এবং নির্ধারিত হোস্টটি পরে শুধু পড়ার জন্য দেখানো হয়। SSH সংযোগ ও রিমোট ডেমন Host-এর দায়িত্বে থাকে, আর বান্ডেল ছাড়া Host শুধু এই অপশনটি লুকায়।

প্লাগইন ম্যানেজার অফিসিয়াল কানেক্টরগুলোও তালিকাভুক্ত করে এবং Host পরীক্ষামূলক Connectors বান্ডল চালু করলে কাস্টম MCP সার্ভার পরিচালনা, অন্য টুল থেকে আমদানি ও কানেক্টর অ্যাকাউন্ট দেখায়; অনুমোদন পৃষ্ঠাগুলো একই Host Web প্রক্সির মাধ্যমে অ্যাপের ভেতরে খোলে, আর Host এসব সেবা না দিলে সংশ্লিষ্ট এন্ট্রিগুলো লুকানো থাকে।

Host যখন অফিসিয়াল `@deepseek-ai/dsh-timeline` প্লাগইন সক্রিয় করে, অ্যাপটি তার `timeline` সেশন প্রজেকশন পড়ে: «চ্যাট» ও «ট্র্যাজেক্টরি»-র পাশে «টাইমলাইন» এন্ট্রি দেখা যায় এবং সক্রিয় টাস্ক ট্রির বিভক্ত অগ্রগতি বার ইনপুট বাক্সের উপরে ভাসমান অবস্থায় থাকে। Host এই প্রজেকশন প্রকাশ না করলে দুটোই লুকানো থাকে।

সেটিংসে রিমোট সংযোগ দেখায় যখন Host `remoteConnection` প্লাগইন রাখে: অ্যাপটি token সহ লগইন লিঙ্কসহ অ্যাক্সেস ঠিকানা, QR লগইন, পেয়ারিং অনুমোদন এবং ডিভাইস ব্যবস্থাপনা দেখায়; প্লাগইন ছাড়া Host এই বৈশিষ্ট্য অনুপলব্ধ দেখায়। সংযোগের সময় এবং অন্তর্নির্মিত Web পৃষ্ঠা খোলার আগে অ্যাপ সংরক্ষিত লঞ্চ token হালনাগাদ করতে `remoteConnection/loginUrl` পড়ে, যাতে Web সর্বদা বর্তমান token দিয়ে খোলে; পুরোনো Host সংরক্ষিত token ব্যবহার চালিয়ে যায়। অ্যাপের নিজের সংযোগ লঞ্চ token, মালিকের অনুমোদিত পেয়ারিং কোড বা স্ক্যান করা লগইন QR কোড দিয়ে সাইন ইন করতে পারে।

প্লাগইন পৃষ্ঠার অন্তর্নির্মিত প্লাগইন সেটিংসে এখন «কম্পিউটার ব্যবহার» আইটেমটি থাকে যখন Host তার `ui-cua` এন্ট্রি সরবরাহ করে, সক্রিয়করণ ও পছন্দের সুইচসহ; সাবএজেন্টের ডিফল্ট মডেল রুট; এবং প্রতি-ক্ষমতাভিত্তিক বিলিংসহ ওয়েব অনুসন্ধান ও আনয়নের সরবরাহকারী নির্বাচক। সরবরাহকারী তালিকা ছাড়া Host পুরোনো API মোড অনুসন্ধান সুইচ রেখে দেয়। বান্ডেল সেটিংস সমর্থিত প্লাগইন পৃষ্ঠাগুলোও দেখায়: টাইমলাইন সেটিংস, Forge-এর worktree ও GitHub/GitLab হোস্ট তালিকা, রিজনিং অনুবাদের সরবরাহকারী নির্বাচন, ভয়েস-ইনপুটের পরিষেবা/ভাষা/প্রস্তুতির নিয়ন্ত্রণ, এবং জোরে পড়ার ভয়েস নির্বাচন। Host তার সেটিংস নেমস্পেস বা Remote সরবরাহ না করা পর্যন্ত প্রতিটি বিভাগ লুকানো থাকে। অ্যাপ এখনও «কম্পিউটার ব্যবহার»-এর নেটিভ অনুমতি প্যানেল, ভয়েস-ইনপুট মাইক্রোফোন সেটআপ, জোরে পড়ার নমুনা শোনা, IM বট পৃষ্ঠা বা ডেভেলপার Inspector সারি সমর্থন করে না।

## রেফারেন্স

- [DeepSeek Harness](https://github.com/deepseek-ai/deepseek-harness)
- [OpenCode Mobile Mesh](https://github.com/chliny/opencode-mobile-mesh)
- [DeepSeek Harness Mobile](https://github.com/sorsama/deepseek-harness-mobile)

## লাইসেন্স

[MIT License](LICENSE)। DeepSeek Harness ও তার branding নিজ নিজ মালিকের সম্পত্তি।
