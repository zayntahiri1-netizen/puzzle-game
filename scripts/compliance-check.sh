#!/usr/bin/env bash
# ════════════════════════════════════════════════════════════════════
#  compliance-check.sh — يفحص الكود قبل كل رفع إلى Google Play
#
#  يفحص ما يمكن فحصه آلياً من سياسات Google Play. ما لا يمكن فحصه من
#  الكود (حالة الجهة التجارية، استمارة أمان البيانات، إبطال المفاتيح
#  من لوحات المزوّدين) مذكور في نهاية التقرير كإجراءات يدوية.
#
#  الاستعمال:  bash scripts/compliance-check.sh
# ════════════════════════════════════════════════════════════════════
set -uo pipefail
cd "$(dirname "$0")/.."

G='\033[0;32m'; R='\033[0;31m'; Y='\033[1;33m'; C='\033[0;36m'; B='\033[1m'; N='\033[0m'
FAIL=0
MANIFEST="android/app/src/main/AndroidManifest.xml"
VARS="android/variables.gradle"

ok()   { echo -e "  ${G}✓${N} $1"; }
bad()  { echo -e "  ${R}✗${N} $1"; FAIL=1; }
note() { echo -e "  ${Y}•${N} $1"; }

echo -e "${B}════════════════════════════════════════════════${N}"
echo -e "${B}  فحص امتثال Decipher Tahiro لسياسات Google Play${N}"
echo -e "${B}════════════════════════════════════════════════${N}"

# ── ① الأذونات المقيَّدة ───────────────────────────────────────────
echo
echo -e "${C}① الأذونات المقيَّدة${N}"
declare -A RESTRICTED=(
  [ACCESS_FINE_LOCATION]="الموقع الدقيق — إلزامي 27 يناير 2027"
  [ACCESS_COARSE_LOCATION]="الموقع التقريبي"
  [READ_CONTACTS]="جهات الاتصال — يلزم بيان في Console"
  [MANAGE_EXTERNAL_STORAGE]="الوصول إلى كل الملفات"
  [READ_SMS]="الرسائل القصيرة"
  [READ_CALL_LOG]="سجلّ المكالمات"
  [BIND_ACCESSIBILITY_SERVICE]="خدمة إمكانية الوصول"
  [NEARBY_WIFI_DEVICES]="الأجهزة القريبة"
  [CHANGE_WIFI_MULTICAST_STATE]="البثّ المتعدّد على الشبكة المحلية"
  [QUERY_ALL_PACKAGES]="استعلام كل التطبيقات"
)
HAS_RESTRICTED=0
for perm in "${!RESTRICTED[@]}"; do
  if grep -q "$perm" "$MANIFEST" 2>/dev/null; then
    bad "$perm مُعلَن — ${RESTRICTED[$perm]}"
    HAS_RESTRICTED=1
  fi
done
[ "$HAS_RESTRICTED" -eq 0 ] && ok "لا إذن مقيَّد — لا يلزم أي نموذج بيان في Play Console"
note "الأذونات المُعلَنة: $(grep -o 'android.permission.[A-Z_]*\|gms.permission.[A-Z_]*' "$MANIFEST" 2>/dev/null | sed 's/.*permission\.//' | sort -u | tr '\n' ' ')"

# ── ② المحتوى الذي ينشئه المستخدم (UGC) ──────────────────────────
# الاسم المستعار يكتبه اللاعب ويراه غيره، فهو UGC بتعريف Google.
# متطلباتها الأربعة على التطبيقات ذات المحتوى المتاح علناً:
echo
echo -e "${C}② المحتوى الذي ينشئه المستخدم${N}"
grep -q 'id="ugcAgree"' www/index.html 2>/dev/null \
  && ok "① قبول الشروط قبل إنشاء الاسم" \
  || bad "① لا خانة موافقة على الشروط قبل إنشاء الاسم"
grep -q "يُمنع اختيار أسماء مسيئة" www/terms.html 2>/dev/null \
  && ok "② الشروط تُعرّف المحتوى المحظور" \
  || bad "② الشروط لا تُعرّف المحتوى المحظور"
grep -q "function _ugcReportDialog" www/index.html 2>/dev/null \
  && ok "③ الإبلاغ عن لاعب داخل التطبيق" \
  || bad "③ لا توجد وسيلة إبلاغ داخل التطبيق"
grep -q "function _ugcBlock" www/index.html 2>/dev/null \
  && ok "④ حظر لاعب داخل التطبيق" \
  || bad "④ لا توجد وسيلة حظر داخل التطبيق"
if grep -q "_UGC_BAD" www/index.html 2>/dev/null; then
  NB=$(grep -A14 "_UGC_BAD = \[" www/index.html | grep -oE "'[^']+'" | wc -l | tr -d ' ')
  ok "فلترة الأسماء المسيئة مُفعَّلة (~$NB جذراً)"
else
  bad "لا فلترة على الأسماء المسيئة"
fi

# ── ②-ب الخصوم الآليون (السلوك المخادع) ──────────────────────────
echo
echo -e "${C}②-ب اللعب الجماعي${N}"
if grep -q "isBot:true" www/index.html 2>/dev/null; then
  note "اللعبة تولّد خصوماً آليين لتقليل زمن الانتظار"
  grep -q "ugc_bot_notice" www/index.html 2>/dev/null \
    && ok "غرفة الانتظار تُفصح عن ذلك" \
    || bad "لا إفصاح في الواجهة — التطبيق يقول «تم العثور على منافس» دون بيان"
  grep -q "🤖" www/terms.html 2>/dev/null \
    && ok "صفحة الشروط تُفصح عن ذلك" \
    || note "صفحة الشروط لا تذكره"
else
  ok "لا خصوم آليين في الكود"
fi

# ── ③ المزوّدون الخارجيون وقواعد قاعدة البيانات ──────────────────
echo
echo -e "${C}③ المزوّدون الخارجيون وقاعدة البيانات${N}"
if [ -f database.rules.json ]; then
  # نتحقّق كما يتحقّق Firebase CLI: المستوى الأعلى لا يقبل إلا "rules".
  # فحص JSON العادي يقبل مفاتيح مثل "//" ويمرّرها، ثم يفشل النشر بـ
  # «Expected 'rules' property» بعد رفع الموقع.
  if command -v python3 >/dev/null 2>&1 && [ -f scripts/check-db-rules.py ]; then
    if OUT=$(python3 scripts/check-db-rules.py database.rules.json 2>&1); then
      ok "قواعد Firebase تمرّ من فحص Firebase CLI"
      echo "$OUT" | tail -n +2 | sed 's/^/      /'
    else
      bad "قواعد Firebase سترفضها Firebase عند النشر:"
      echo "$OUT" | sed 's/^/      /'
    fi
  else
    # بديل بلا بايثون: على الأقل تأكّد أنّ أول مفتاح هو rules
    FIRST=$(grep -oE '"[^"]+"[[:space:]]*:' database.rules.json | grep -v '^"//' | head -1)
    case "$FIRST" in
      '"rules"'*) ok "قواعد Firebase: المفتاح الأعلى هو rules" ;;
      *) bad "المفتاح الأعلى في database.rules.json ليس rules — Firebase سيرفضه" ;;
    esac
    grep -A10 '"payments"' database.rules.json | grep -q '"\.write": *false' \
      && ok "مسار payments مغلق" || bad "مسار payments غير مغلق"
  fi
  grep -q '"database"' firebase.json 2>/dev/null \
    && ok "القواعد مربوطة في firebase.json (تُنشر مع deploy)" \
    || bad "القواعد غير مربوطة في firebase.json — لن تُنشر"
else
  bad "لا ملف database.rules.json — قواعد قاعدة البيانات غير معروفة"
fi
for g in paypal binance sellix skrill neteller; do
  grep -qi "$g" www/index.html 2>/dev/null && bad "بقايا بوابة دفع خارجية: $g"
done
grep -qi "paypal" www/index.html 2>/dev/null || ok "لا بقايا لبوابات الدفع الخارجية"
if [ -f www/hydra-engine.js ]; then
  # يتعامل مع الشكلين: المزوّد على عدّة أسطر، أو على سطر واحد
  # مثل  peerjs: { enabled: true }
  ACTIVE=$(awk '
    /^[[:space:]]*(photon|ably|pubnub|supabase|peerjs)[[:space:]]*:[[:space:]]*\{/ {
      match($0, /(photon|ably|pubnub|supabase|peerjs)/)
      cur = substr($0, RSTART, RLENGTH)
      if ($0 ~ /enabled[[:space:]]*:[[:space:]]*true/) { print cur; cur = "" }
      next
    }
    cur != "" && /enabled[[:space:]]*:[[:space:]]*true/ { print cur; cur = "" }
    cur != "" && /^[[:space:]]*\}/ { cur = "" }
  ' www/hydra-engine.js | tr '\n' ' ')
  CNT=$(echo "$ACTIVE" | wc -w | tr -d ' ')
  note "$CNT مزوّد مُفعَّل: ${ACTIVE:-—}"
  note "كل مزوّد مُفعَّل يجب أن يكون مُعلَناً في استمارة أمان البيانات في Play Console"
else
  ok "لا طبقة مزوّدين خارجيين"
fi

# ── ④ إعدادات الإعلانات ───────────────────────────────────────────
echo
echo -e "${C}④ AdMob والجمهور المستهدف${N}"
# إعداد AdMob انتقل إلى مسار google (src/gms/.../AdMobEngine.java)
MA="android/app/src/gms/java/com/deciphertahiro/app/AdMobEngine.java"
for pair in "TAG_FOR_CHILD_DIRECTED_TREATMENT_FALSE:ليس موجّهاً للأطفال" \
            "TAG_FOR_UNDER_AGE_OF_CONSENT_FALSE:ليس لمن هم دون سنّ الموافقة" \
            "MAX_AD_CONTENT_RATING_T:تصنيف محتوى الإعلانات = للمراهقين"; do
  k="${pair%%:*}"; d="${pair#*:}"
  grep -q "$k" "$MA" 2>/dev/null && ok "$d" || bad "$k غير مضبوط — $d"
done

# ── ④-ب الوساطة ومسار هواوي ──
BG=android/app/build.gradle
grep -q "gmsImplementation 'com.google.ads.mediation:unity" "$BG"  && ok "محوّل وساطة Unity (مسار gms)" || bad "محوّل Unity مفقود"
grep -q "gmsImplementation 'com.google.ads.mediation:pangle" "$BG" && ok "محوّل وساطة Pangle (مسار gms)" || bad "محوّل Pangle مفقود"
grep -q "artifact.bytedance.com/repository/pangle" android/build.gradle && ok "مستودع Pangle مُضاف" || bad "مستودع Pangle مفقود — سيفشل البناء"
if grep -E "^\s*(implementation|huaweiImplementation).*(play-services-ads|user-messaging-platform|firebase)" "$BG" >/dev/null; then
  bad "مكتبة Google خارج gmsImplementation — ستصل إلى مسار هواوي"
else
  ok "مسار هواوي بلا AdMob ولا UMP ولا Firebase"
fi
grep -A4 "^        gms {" "$BG" | grep -q "setDefault(true)" && ok "نكهة gms هي الافتراضية" || bad "نكهة gms ليست الافتراضية"
[ -d android/app/src/google ] && bad "مجلّد src/google قديم ما زال موجوداً — يجب أن يكون src/gms" || true
WF=".github/workflows/build.yml"
grep -q "bundleGmsRelease" "$WF" && grep -q "assembleHuaweiRelease" "$WF" && ok "CI يبني AAB لـ gms و APK لهواوي" || bad "CI لا يبني المسارين"
grep -q "3-huawei-appgallery-APK" "$WF" && grep -q "1-google-play-AAB-gms" "$WF" && ok "Artifacts منفصلة لكل متجر" || bad "Artifacts غير منفصلة"
grep -q "unity-ads:4\.22\.0'" "$BG" && ok "Unity Ads مثبَّت عند 4.22.0 (الواجهة المستعملة تُحذف في 5.0)" \
  || bad "Unity Ads غير مثبَّت عند 4.22.0"
grep -q "pub-1725525147318224, DIRECT" www/app-ads.txt 2>/dev/null \
  && ok "app-ads.txt يحمل سطر AdMob الخاص بك" || bad "سطر AdMob المباشر مفقود من app-ads.txt — سيفشل تحقّق الملكية"
for L in "pangleglobal.com, 5047808, DIRECT" "unity.com, 23777771, DIRECT"; do
  grep -q "$L" www/app-ads.txt 2>/dev/null && ok "app-ads.txt: $L" || bad "app-ads.txt بلا: $L"
done
grep -q "user-messaging-platform" android/app/build.gradle 2>/dev/null \
  && ok "UMP مُدمج (موافقة GDPR وولايات أمريكية)" || bad "UMP غير مُدمج"
[ -f www/app-ads.txt ] && ok "app-ads.txt موجود" || bad "app-ads.txt مفقود"

# ── ⑤ إصدارات SDK ─────────────────────────────────────────────────
echo
echo -e "${C}⑤ إصدارات SDK${N}"
TS=$(grep -o "targetSdkVersion = [0-9]*" "$VARS" 2>/dev/null | grep -o '[0-9]*')
MS=$(grep -o "minSdkVersion = [0-9]*"    "$VARS" 2>/dev/null | grep -o '[0-9]*')
[ "${TS:-0}" -ge 36 ] && ok "targetSdk = $TS" || bad "targetSdk = ${TS:-?} — المطلوب 36 على الأقل"
note "minSdk = ${MS:-?}"
if [ "${TS:-0}" -ge 37 ]; then
  note "تستهدف Android 17: إن أعدت تفعيل PeerJS فيلزمك نموذج بيان «الوصول إلى الشبكة المحلية»"
fi

# ── ⑥ الصفحات القانونية ───────────────────────────────────────────
echo
echo -e "${C}⑥ الصفحات القانونية${N}"
for f in privacy-policy terms delete-account; do
  if [ -f "www/$f.html" ]; then
    grep -q "Ahmed Bakkali Tahiri" "www/$f.html" \
      && ok "$f — تذكر اسم المطوّر" \
      || bad "$f — لا تذكر اسم المطوّر (سبب رفض سابق)"
  else
    bad "www/$f.html مفقود"
  fi
done

# ── ⑦ حذف الحساب ─────────────────────────────────────────────────
# Google تشترط مسارَين على كل تطبيق يتيح إنشاء حساب: رابط ويب،
# ومسار داخل التطبيق نفسه.
echo
echo -e "${C}⑦ حذف الحساب${N}"
grep -q "function _dtDeleteAccountRun" www/index.html 2>/dev/null \
  && ok "مسار الحذف داخل التطبيق موجود" \
  || bad "لا مسار حذف داخل التطبيق — Google تشترطه مع رابط الويب"
grep -q "_dtDeleteAccountUI()" www/index.html 2>/dev/null \
  && ok "الزرّ ظاهر في الواجهة" \
  || bad "الدالة موجودة لكن لا زرّ يستدعيها"
if grep -q "users/' + safeKey).remove\|users/'+safeKey).remove" www/index.html 2>/dev/null; then
  ok "الحذف يشمل سجلّ Firebase"
else
  bad "الحذف لا يمسّ سجلّ Firebase — يُحذف محلياً فقط"
fi
# التعليمات في الصفحة القانونية يجب أن تصف المسار الحقيقي
if grep -q "حذف حسابي" www/index.html 2>/dev/null; then
  ok "تعليمات الصفحة القانونية تطابق المسار الحقيقي"
else
  bad "تعليمات الصفحة القانونية تصف مساراً غير موجود"
fi

# ── ⑧ إنشاء الغرف ────────────────────────────────────────────────
# ديسمبر 2026: سجلّ لاعب واحد بلا stats في قاعدة البيانات المشتركة أسقط
# updateLB()، ومعها saveData() — فتوقّف إنشاء كل الغرف بصمت على كل الأجهزة.
echo
echo -e "${C}⑧ إنشاء الغرف${N}"
IX=www/index.html
[ "$(grep -c '_isLbUser' "$IX" 2>/dev/null)" -ge 5 ] \
  && ok "كل مداخل لوحة الصدارة تستبعد السجلّات الناقصة" \
  || bad "_isLbUser غير مطبَّق على كل المداخل (التحميل، المستمعان، updateLB)"
grep -q "try{ _updateLBUnsafe(period); }" "$IX" 2>/dev/null \
  && ok "لوحة الصدارة لا ترمي إلى من يستدعيها" \
  || bad "updateLB غير محمية — عطل فيها يوقف saveData وإنشاء الغرف"
grep -q "Firebase save (sync)" "$IX" 2>/dev/null \
  && ok "saveData تلتقط الرفض المتزامن من Firebase" \
  || bad "saveData قد ترمي متزامناً فتوقف من يستدعيها"
grep -q "hasChildren(\['username', 'stats'\])" database.rules.json 2>/dev/null \
  && ok "القواعد تمنع سجلّ لاعب بلا stats" \
  || bad "القواعد تقبل سجلّ لاعب بلا stats"

# ── الخلاصة ───────────────────────────────────────────────────────
echo
if [ "$FAIL" -eq 0 ]; then
  echo -e "${G}${B}════ فحص الكود: نجح بالكامل ════${N}"
else
  echo -e "${R}${B}════ فحص الكود: توجد إخفاقات — أصلحها قبل الرفع ════${N}"
fi

echo
echo -e "${Y}${B}إجراءات لا تُفحص من الكود — في Play Console:${N}"
echo -e "  ${B}1.${N} حالة الجهة التجارية (Trader status) — مطلوبة من نوفمبر 2026"
echo -e "  ${B}2.${N} استمارة أمان البيانات — يجب أن تُعلِن كل مزوّد مُفعَّل في القسم ③"
echo -e "  ${B}3.${N} تفويض اليابان قبل 1 ديسمبر 2026 — إن ظهر إشعار في Console"
echo -e "  ${B}4.${N} اسم المطوّر في Play Console = Ahmed Bakkali Tahiri"

[ "$FAIL" -eq 0 ] || exit 1
