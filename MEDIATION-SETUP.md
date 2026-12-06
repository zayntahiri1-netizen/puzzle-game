# إعداد الوساطة (Unity Ads + Pangle) ونسخة هواوي — خطوة بخطوة

> الكود جاهز. ما بقي هو ربط اللوحات (AdMob / Unity / Pangle) ببعضها.
> في نظام «المزايدة داخل التطبيق» (Bidding) **لا تُكتب معرّفات Unity وPangle في الكود** —
> تُكتب في لوحة AdMob فقط. الاستثناء الوحيد: نسخة هواوي (تستعمل Unity مباشرة).

---

## الجزء ①: قيم يجب أن تتأكّد منها قبل أي شيء

| القيمة | ما لديك | ما يجب التحقّق منه |
|---|---|---|
| Unity Game ID (أندرويد) | `800489952` | معرّفات ألعاب Unity عادةً **7 أرقام**. افتح Unity Dashboard ← Monetization ← Projects ← مشروعك ← **Game IDs** وانسخ رقم **Android** تحديداً. إن اختلف، غيّره في `android/app/build.gradle` (مسار huawei) وفي AdMob. |
| Unity Organization Core ID | `23777771` | موجود في app-ads.txt. تحقّق أنه يطابق ما في Unity Dashboard ← Monetization ← **app-ads.txt**. |
| Pangle **App ID** | `8951251` ✅ | هذا ما يُكتب في AdMob. أما `5047808` فهو **معرّف الحساب** ومكانه app-ads.txt فقط. |
| Pangle Native `983993229` | غير مستعمل | التطبيق لا يعرض إعلانات أصلية (Native)؛ لا حاجة لربطه. |
| Pangle App Open `890208400` | — | تأكّد في AdMob أن Pangle متاح كمصدر مزايدة لوحدة «فتح التطبيق»؛ إن لم يظهر فاتركه. |
| مواضع Unity `BP_*` | Banner / Interstitial / Rewarded | تأكّد أنها موجودة بنفس الأسماء حرفياً (حساسة لحالة الأحرف). |

---

## الجزء ②: Unity Ads (لوحة Unity)

1. ادخل إلى **cloud.unity.com** ← **Grow** ← **Monetization**.
2. اختر مشروعك ← **Ad Units**: تأكّد من وجود
   `BP_Banner_Android` و`BP_Interstitial_Android` و`BP_Rewarded_Android` تحت منصة **Android**.
3. لكل وحدة: اجعل **Bidding** مفعّلاً (هذه وحدات مزايدة لـ AdMob).
4. **نسخة هواوي** تستعمل الوحدات نفسها مباشرةً. إن لاحظت أنها لا تمتلئ في هواوي،
   أنشئ ثلاث وحدات جديدة **Waterfall** (مثل `HW_Rewarded_Android`…) وضع أسماءها
   في `android/app/build.gradle` ← `productFlavors { huawei { … } }`.
5. **Monetization ← app-ads.txt**: انسخ السطر المعروض وتأكّد أنه مطابق للسطر الموجود في الملف.

## الجزء ③: Pangle (لوحة Pangle)

1. ادخل إلى **pangleglobal.com** ← **Apps** ← تطبيقك (أو **Add App** إن لم يكن مضافاً،
   مع رابط Google Play).
2. تأكّد أن **App ID** = `8951251`.
3. **Ad Placements**: تأكّد أن المعرّفات التالية من نوع **Bidding** (المزايدة):
   - Interstitial `983993239` · Rewarded `983993224` · Banner `983993225` · App Open `890208400`
4. **Integration / Mediation**: اختر **AdMob** كمنصة وساطة إن طُلب منك.

## الجزء ④: AdMob — ربط المصدرين (الأهم)

لكل وحدة من وحداتك افعل هذا مرة واحدة:

1. **apps.admob.com** ← **Mediation** ← **Create mediation group**.
2. Ad format: اختر النوع (Banner / Interstitial / Rewarded / App open) ← Platform: **Android**.
3. **Ad units** ← **Add ad units** ← اختر الوحدة المطابقة من الجدول أدناه.
4. في قسم **Bidding** ← **Add ad source**:
   - **Unity Ads** ← أدخل **Game ID** و**Placement ID**.
   - **Pangle** ← **App ID** = `8951251` و**Placement ID** من الجدول.
5. احفظ. (قد يُطلب منك أوّلاً قبول اتفاقية الشريك في **Ad sources** — اقبلها.)

| وحدة AdMob | النوع | Unity Placement | Pangle Placement |
|---|---|---|---|
| …/8202184955 | Banner | `BP_Banner_Android` | `983993225` |
| …/9515266622 | Interstitial | `BP_Interstitial_Android` | `983993239` |
| …/8186294544 ، …/1934757136 ، …/8533357446 | Rewarded | `BP_Rewarded_Android` | `983993224` |
| …/4776542896 | App open | — (Unity لا يدعمه) | `890208400` |
| …/6290337489 ، …/7778110751 | Rewarded interstitial | — | — (لا يدعمه أيّ منهما عبر هذه المعرّفات) |

### الموافقة (GDPR) — لا تنسها
**Privacy & messaging** ← رسالة **GDPR** ← **Ad partners** ← تأكّد أن **Unity Ads** و**Pangle**
مُدرجان (أو أضفهما) ← **Publish**. بدون ذلك لن يتلقّى المصدران موافقة المستخدم الأوروبي.

### التأكّد من أن الربط يعمل
1. **Settings ← Test devices**: أضف هاتفك.
2. ابنِ نسخة **gmsDebug**، افتح التطبيق، وهزّ الهاتف أو استعمل **Ad Inspector**
   (يظهر للأجهزة التجريبية) — سترى Unity وPangle بحالة «Ready».
3. بعد 24–48 ساعة: **Reports ← Mediation** تُظهر الطلبات لكل مصدر.

---

## الجزء ⑤: نسخة هواوي (AppGallery)

- **أين تجد الملفات**: GitHub ← **Actions** ← آخر تشغيل ← أسفل الصفحة **Artifacts**:
  | اسم الـ Artifact | المحتوى | وجهته |
  |---|---|---|
  | `1-google-play-AAB-gms` | `app-gms-release.aab` | **Google Play** (هذا وحده يُرفع على Play) |
  | `2-test-only-APK-gms` | `app-gms-release.apk` | للتثبيت على هاتفك للاختبار فقط |
  | `3-huawei-appgallery-APK` | `app-huawei-release.apk` | **AppGallery** |
- البناء **يفشل عمداً** إن وُجدت أي مكتبة إعلانات من Google داخل APK هواوي،
  فلا يمكن أن يصلك ملف مختلط.
- **AppGallery Connect** ← **My apps** ← **New app** ← أندرويد ← ارفع الـ APK.
- اسم الحزمة نفسه `com.deciphertahiro.app`. هذا مسموح، لكنه يعني أن المستخدم لا يستطيع
  تثبيت النسختين معاً على جهاز واحد (لا مشكلة عملياً).
- **ما الذي يختلف في هواوي**: لا AdMob، لا UMP، لا Firebase Auth. تظهر نافذة موافقة بسيطة
  (7 لغات) عند أول تشغيل، ويمكن تغيير الاختيار من زر «الخصوصية» نفسه في الإعدادات.
  لا يوجد إعلان «فتح التطبيق» في هواوي.
- تسجيل الدخول وقاعدة البيانات يعملان في هواوي كما هما، لأن اللعبة تستعمل Firebase
  عبر JavaScript داخل الصفحة (لا يحتاج خدمات Google Play).

## الجزء ⑥: Google Play — استمارة أمان البيانات
أضف **Unity Ads** و**Pangle** كمزوّدي SDK يجمعون: معرّف الإعلانات، بيانات الجهاز،
وتفاعل الإعلانات — لغرض «الإعلانات» و«التحليلات».

## الجزء ⑦: حدود معروفة (بصراحة)
- إشارة «عدم البيع» في الولايات الأمريكية تُمرَّر لـ Unity وPangle من `IABUSPrivacy_String`.
  إن كانت رسالة الولايات الأمريكية في AdMob تكتب **GPP** فقط، فالمصدران يفترضان الموافقة
  (السلوك الافتراضي لهما). الحلّ: في AdMob ← US states ← فعّل إخراج **IAB US Privacy** أيضاً إن ظهر.
- Unity Ads مثبَّت على **4.22.0** عن قصد: الواجهة المستعملة ستُحذف في 5.0.
  لا ترفع الإصدار دون مراجعة `UnityEngine.java`.
