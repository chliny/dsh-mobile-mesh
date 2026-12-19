<p align="center"><img src="assets/app-icon.svg" alt="โลโก้ DSH Mobile Mesh" width="180"></p>
<h1 align="center">DSH Mobile Mesh</h1>
<p align="center"><a href="README.md">English</a> · <a href="README.zh-CN.md">中文</a> · <a href="README.hi.md">हिन्दी</a> · <a href="README.es.md">Español</a> · <a href="README.fr.md">Français</a> · <a href="README.ar.md">العربية</a> · <a href="README.bn.md">বাংলা</a> · <a href="README.pt.md">Português</a> · <a href="README.ru.md">Русский</a> · <a href="README.ur.md">اردو</a> · <b>ไทย</b></p>

## คุณสมบัติ

DSH Mobile Mesh คือรีโมต Android แบบไม่เป็นทางการสำหรับ [DeepSeek Harness](https://github.com/deepseek-ai/deepseek-harness) โดย Agent, Shell, ไฟล์ และ workspace ยังคงทำงานบนเซิร์ฟเวอร์ที่ติดตั้ง DeepSeek Harness

- ดู workspace, session, ประวัติ และคำตอบแบบสตรีม
- ดูผลลัพธ์ของเครื่องมือ และส่งข้อความ รูปภาพ หรือไฟล์
- จัดการ goals, plans, approvals, questions, jobs, workflows และ subagents
- เปลี่ยนโมเดล presets และ skills รวมถึงเรียกใช้ slash commands ของ DeepSeek Harness
- เมื่อเปิดใช้งานปลั๊กอิน **คำขอเปลี่ยนแปลงและเวิร์กทรี** บน Host แล้ว ให้เปิดมุมมองการเปลี่ยนแปลงจากส่วนหัวของหน้าแชต เปรียบเทียบสาขาหรือคอมมิต เพิ่มความคิดเห็นบนบรรทัด diff ที่เจาะจงลงในช่องป้อนข้อความ ตรวจสอบคำขอเปลี่ยนแปลงที่ผูกอยู่ และเริ่มเซสชันในเวิร์กทรีใหม่

### การเชื่อมต่อ Mesh

แอปมีเครือข่าย ZeroTier/libzt หรือ Tailscale/tsnet แบบ userspace ใน Android และส่งต่อ native HTTP/WebSocket interface ของ DeepSeek Harness ไปยังโทรศัพท์ ไม่ต้องเปลี่ยนวิธีเริ่มทำงานของ DeepSeek Harness หรือติดตั้ง plugin และไม่ต้องใช้ VPN ระดับระบบของ Android สามารถเพิ่ม SSH บน Direct, ZeroTier หรือ Tailscale ได้ ทำให้ DeepSeek Harness ยังคงรับฟังที่ `127.0.0.1`

![แผนผังการเชื่อมต่อ DSH Mobile Mesh](assets/mesh-connection-th.svg)

## วิธีใช้

1. เรียกใช้ `dsh web` บนเซิร์ฟเวอร์
2. ก่อนใช้ ZeroTier หรือ Tailscale ให้ติดตั้งและลงชื่อเข้าใช้ node ที่เกี่ยวข้องบนเซิร์ฟเวอร์ซึ่งรัน DeepSeek Harness: ติดตั้ง [ZeroTier](https://www.zerotier.com/download/) และเข้าร่วม network เดียวกับแอป หรือ ติดตั้ง [Tailscale](https://tailscale.com/docs/install) และลงชื่อเข้าใช้ Tailnet เดียวกัน
3. ดาวน์โหลด APK จาก [GitHub Releases](https://github.com/sorsama/deepseek-harness-mobile/releases)
4. เลือก Direct, ZeroTier หรือ Tailscale โดย SSH เป็นชั้นเสริมสำหรับทั้งสามแบบ
5. ป้อน launch token ของ DeepSeek Harness เมื่อแอปแจ้ง

## ความปลอดภัย

DeepSeek Harness สามารถรันคำสั่งและอ่านเขียนไฟล์บนเครื่องโฮสต์ได้ อย่าเปิดพอร์ตที่ไม่มีการป้องกันสู่สาธารณะ และรักษา token, SSH key และข้อมูล Mesh ให้ปลอดภัย

## ความเข้ากันได้และฐานโปรโตคอล

ปัจจุบันรองรับได้ถึง DeepSeek Harness `v0.3.0-rc.4` (`9e7a095561`)

แอปไม่ถือว่ามีความสามารถตามเลขเวอร์ชัน แต่จะตรวจสอบ interface ของ Host เมื่อเชื่อมต่อ เพื่อตัดสินว่าความสามารถนั้นมีหรือไม่และควรใช้ interface รุ่นใด และยังทำงานร่วมกับ Host รุ่นเก่าได้

Harness 0.2.3 ย้ายเส้นทางของแค็ตตาล็อกโมเดลและเดสก์ท็อปเนทีฟออกจากเนมสเปซ `session`; ไคลเอนต์จะเรียกเส้นทางใหม่ก่อน และจะถอยไปใช้รูปแบบเดิมเมื่อ Host ตอบ 404 เท่านั้น

Harness 0.3.0 แสดงเซสชันที่มา `rewind` เป็นเซสชันปกติ เผยแพร่ `agentPresetSelectable` ให้การเลือกพรีเซ็ตเป็นไปตามกฎของ Host และให้คืนเทอร์มินัลให้เอเจนต์ได้

Harness 0.3.0-rc.2 เพิ่มกำหนดเวลาที่ Host เป็นเจ้าของให้คำถามแบบบล็อก (ตัวระบุ `timeout` ในคำขอ สังเกตผ่าน `userQuestions/watchTimeout` และปิดใช้ผ่าน `userQuestions/holdTimeout`) และย้ายการสร้างบทสนทนาข้างเคียงออกจาก `session/fork` ไปเป็นปลั๊กอิน `sidechat` แยกต่างหาก

แอปรองรับทั้งสองรุ่นของชุด `client-ui-exec-host` แบบเลือกได้ Host ถึงรุ่น 0.3.0-rc.3 ให้เซสชันใหม่เลือกโฮสต์การทำงานที่ลงทะเบียนไว้สำหรับการเรียกเครื่องมือได้ ตั้งแต่ 0.3.0-rc.4 ตัวเลือกอิงกับเวิร์กสเปซ: การเลือกโฟลเดอร์บนโฮสต์จะสร้างเวิร์กสเปซระยะไกลที่นั่น เริ่มเซสชันในนั้น และแสดงโฮสต์ที่กำหนดไว้แบบอ่านอย่างเดียว Host ดูแลการเชื่อมต่อ SSH และดีมอนระยะไกล ส่วน Host ที่ไม่ได้เปิดชุดนี้จะซ่อนตัวเลือกนี้

หน้าจัดการปลั๊กอินแสดงคอนเน็กเตอร์อย่างเป็นทางการด้วย และเมื่อ Host เปิดใช้บันเดิล Connectors แบบทดลอง จะจัดการเซิร์ฟเวอร์ MCP แบบกำหนดเอง นำเข้าจากเครื่องมืออื่น และแสดงบัญชีคอนเน็กเตอร์ หน้าการอนุญาตจะเปิดในแอปผ่านพร็อกซี Host Web เดียวกัน และจะซ่อนรายการเมื่อ Host ไม่มีบริการเหล่านั้น

เมื่อ Host เปิดใช้ปลั๊กอินทางการ `@deepseek-ai/dsh-timeline` แอปจะอ่านการฉายภาพเซสชัน `timeline`: มีรายการ «ไทม์ไลน์» อยู่ข้าง «แชท» และ «เส้นทาง» และแถบความคืบหน้าแบบแบ่งส่วนของแผนผังงานที่ใช้งานอยู่จะลอยเหนือช่องป้อนข้อความ ทั้งสองจะซ่อนเมื่อ Host ไม่ได้เผยแพร่การฉายภาพนี้

การตั้งค่าจะมีรายการการเชื่อมต่อระยะไกลเมื่อ Host มีปลั๊กอิน `remoteConnection`: แอปจะแสดงที่อยู่สำหรับเข้าถึงพร้อมลิงก์ลงชื่อเข้าใช้ที่มี token การลงชื่อเข้าใช้ด้วยคิวอาร์โค้ด การอนุมัติคำขอจับคู่ และการจัดการอุปกรณ์ Host ที่ไม่มีปลั๊กอินจะแสดงว่าฟีเจอร์นี้ไม่พร้อมใช้งาน เมื่อเชื่อมต่อและก่อนเปิดหน้าเว็บในแอป แอปจะเรียก `remoteConnection/loginUrl` เพื่ออัปเดต token เริ่มต้นที่บันทึกไว้ หน้าเว็บจึงเปิดด้วย token ปัจจุบันเสมอ ส่วน Host รุ่นเก่ายังคงใช้ token ที่บันทึกไว้ การเชื่อมต่อของแอปเองสามารถลงชื่อเข้าใช้ด้วย token เริ่มต้น โค้ดจับคู่ที่เจ้าของอนุมัติ หรือคิวอาร์โค้ดลงชื่อเข้าใช้ที่สแกนแล้ว

## อ้างอิง

- [DeepSeek Harness](https://github.com/deepseek-ai/deepseek-harness)
- [OpenCode Mobile Mesh](https://github.com/chliny/opencode-mobile-mesh)
- [DeepSeek Harness Mobile](https://github.com/sorsama/deepseek-harness-mobile)

## ใบอนุญาต

[MIT License](LICENSE) เครื่องหมาย DeepSeek Harness เป็นของเจ้าของที่เกี่ยวข้อง
