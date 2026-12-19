# Apple Juice (Android)

แอปรับสายอัตโนมัติจากเบอร์ใน Whitelist (SIM 1 เท่านั้น) สำหรับ Samsung Galaxy S25 FE

## วิธีได้ APK
1. อัปโค้ดทั้งหมดขึ้น repo นี้ (branch main)
2. แท็บ **Actions** → workflow *Android CI* → รอเขียว
3. เข้า run ล่าสุด → **Artifacts** → ดาวน์โหลด `apple-juice-debug-apk` → แตก zip → ติดตั้ง `app-debug.apk`

## วิธีใช้
1. เปิดแอป → แท็บ สิทธิ์ → กด "ขอสิทธิ์ทั้งหมด"
2. แท็บ Whitelist → เพิ่มเบอร์
3. แท็บ ตั้งค่า → ปรับหน่วงเวลา / Speaker
4. แท็บ หน้าหลัก → เปิด Auto Answer
5. ตั้งแอปเป็น "ไม่จำกัดแบตเตอรี่"

## วิธีทำงาน (รุ่น 0.1 / Phase 1 Feasibility)
- ไม่เป็น Default Dialer: ใช้ PhoneStateListener ผูกกับ subscription ของ SIM slot 0 → เห็นเฉพาะสาย SIM 1
- เบอร์ใน Whitelist → รอตามเวลาหน่วง → `TelecomManager.acceptRingingCall()`
- เบอร์อื่น: แอปไม่ทำอะไรเลย สาย Samsung Phone จัดการตามปกติ
- ข้อมูลเก็บในเครื่อง ไม่บันทึกเสียง ไม่ส่งออกอินเทอร์เน็ต (ไม่มี permission INTERNET)

## ข้อจำกัดที่ต้องทดสอบจริง (ยังไม่ได้ทดสอบบนเครื่อง)
- Speakerphone: แอปที่ไม่ใช่ Dialer อาจสั่งเปิดลำโพงไม่สำเร็จบางเครื่อง/One UI → ถ้าไม่ได้ ต้องย้ายไปใช้ InCallService + Default Dialer (Phase 4)
- เลขผู้โทรผ่าน PhoneStateListener ต้องมี READ_CALL_LOG และอาจว่างถ้าผู้โทรซ่อนเบอร์
- ยังไม่มี Release APK (ต้องตั้ง signing ผ่าน GitHub Secrets)
- ยังไม่ได้ทดสอบ Bluetooth / ล็อกหน้าจอ / โทรซ้อน
- ใช้ SharedPreferences+JSON แทน Room ในรุ่นนี้ เพื่อลดความเสี่ยง build
