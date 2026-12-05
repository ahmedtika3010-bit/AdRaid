<div align="center">

<img src="docs/icon.png" width="140" alt="AdRaid">

# AdRaid 🪳💨

**مبيد الإعلانات.** بيرش الإعلانات والنوافذ المنبثقة ورسايل "اقفل مانع الإعلانات"، في المتصفح وعلى الموبايل.

[![Release](https://img.shields.io/github/v/release/ahmedtika3010-bit/AdRaid?label=release&color=b6ff3b&labelColor=18181c)](https://github.com/ahmedtika3010-bit/AdRaid/releases/latest)
![Chrome / Edge](https://img.shields.io/badge/Chrome%20%2F%20Edge-MV3-b6ff3b?labelColor=18181c&logo=googlechrome&logoColor=white)
![Android](https://img.shields.io/badge/Android-7.0%2B-b6ff3b?labelColor=18181c&logo=android&logoColor=white)
![License](https://img.shields.io/badge/license-MIT-b6ff3b?labelColor=18181c)

[**⬇️ تحميل آخر نسخة**](https://github.com/ahmedtika3010-bit/AdRaid/releases/latest) · [English](#english)

</div>

---

## فيه إيه؟

| | **إضافة المتصفح** (Chrome / Edge) | **تطبيق الموبايل** (Android) |
|---|---|---|
| حجب الإعلانات | ✅ قواعد شبكة + إخفاء أماكن الإعلانات | ✅ في **كل التطبيقات** عن طريق DNS |
| النوافذ المنبثقة والتابات الإعلانية | ✅ بتتقفل فورًا (وضع الإبادة الشاملة) | ✅ دومين الإعلان مش بيفتح أصلًا |
| رسايل "اقفل مانع الإعلانات" | ✅ بتتشال، والموقع بيفتكر إن الإعلانات اشتغلت | — |
| مواقع محجوبة من مزوّد النت (Cloudflare) | سكريبت للويندوز | ✅ بتتصلّح لوحدها |
| قايمة الإعلانات | ~210 مدمجين + 3,500 بتتحدث يوميًا | ~210 مدمجين + ~180 ألف ([HaGeZi Multi](https://github.com/hagezi/dns-blocklists)) بتتحدث أسبوعيًا |
| إعلانات جوه التطبيقات (AdMob، Unity، AppLovin...) | — | ✅ |
| سجل الطلبات: احجب أي دومين بلمسة | — | ✅ |
| دومينات المراهنات اللي بتتغير (`1xlite-11151.pro`...) | ✅ أنماط بتمسك أي رقم جديد | ✅ نفس الأنماط |
| الحجم | ~30 KB | ~45 KB |

## إزاي بيشتغل

```mermaid
flowchart LR
    subgraph Browser["🧩 إضافة المتصفح"]
      A[طلب إعلان] -->|declarativeNetRequest| B[ملف بديل فاضي<br/>بنفس حجم الحقيقي]
      C[تابة إعلان جديدة] -->|مش من لينك إنت دوست عليه| D[تتقفل فورًا]
      E[رسالة اقفل المانع] --> F[تتشال والسكرول يرجع]
    end
    subgraph Phone["📱 تطبيق الموبايل"]
      G[أي تطبيق بيسأل عن دومين] --> H{AdRaid DNS<br/>VPN محلي}
      H -->|إعلان| I[0.0.0.0]
      H -->|عادي| J[DNS الحقيقي]
      H -->|IP محجوب من مزوّد النت| K[IP شغّال من Cloudflare]
    end
```

- **ضد كشف مانع الإعلانات:** بدل ما الطلب يفشل (وده بيفضح المانع)، AdRaid بيرجّع ملف بديل مش بيعمل حاجة، بس حجمه زي الملف الحقيقي. وفيه كمان نسخ وهمية من الأدوات اللي المواقع بتسأل عليها (`adsbygoogle`، `googletag`، `fuckAdBlock`...)، وصياد لرسايل SweetAlert والنوافذ اللي بتغطي الصفحة.
- **وضع الإبادة الشاملة:** شغّال على كل المواقع. أي تابة جديدة الموقع يفتحها من غير ما إنت تدوس على لينك حقيقي بتتقفل، والطبقات الشفافة اللي بتسرق أول ضغطة بتتشال. نوافذ تسجيل الدخول والدفع والمشاركة مش بتتقفل، وتقدر تقفل الوضع على أي موقع لوحده.
- **الموبايل:** VPN محلي بيلقط طلبات الـDNS بس. **النت بتاعك مش بيعدّي على أي سيرفر بره.**

---

## التسطيب

### 🧩 الإضافة (Chrome / Edge)
1. نزّل `AdRaid-extension.zip` من [صفحة النسخ](https://github.com/ahmedtika3010-bit/AdRaid/releases/latest) وفكّه.
2. افتح `chrome://extensions` (أو `edge://extensions`) وشغّل **Developer mode**.
3. دوس **Load unpacked** واختار الفولدر اللي فكّيته.

### 📱 الموبايل (Android 7+)
1. نزّل `AdRaid.apk` من [صفحة النسخ](https://github.com/ahmedtika3010-bit/AdRaid/releases/latest) وسطّبه. لو Play Protect حذّرك، اختار "التثبيت على أي حال".
2. افتح التطبيق ودوس **ابدأ الإبادة**، ووافق على طلب الـVPN.
3. عشان يشتغل لوحده بعد الريستارت، دوس **خليه يشتغل دايمًا** وفعّل **Always-on VPN**.
4. تطبيق لسه بيجيب إعلانات؟ افتحه شوية وارجع لـAdRaid، وبص على **سجل الطلبات**: الدومينات اللي فوق هي اللي سأل عليها دلوقتي. دوس على أي واحد واختار **احجب**. ولو حاجة باظت، دوس عليه واختار **اسمح**.

> **مهم:** لو الـ**Private DNS** متظبط على سيرفر معيّن، الإعلانات هتعدّي، فخليه Off أو Automatic (التطبيق هيحذّرك). وفي Chrome على الموبايل، خلي **Use secure DNS** على "مزوّد الخدمة الحالي".

### 🛠️ موقع محجوب من مزوّد النت على الكمبيوتر؟
بعض المزوّدين مش بيوصلوا لعناوين معيّنة من Cloudflare، فالصفحة تطلعلك `ERR_CONNECTION_TIMED_OUT` حتى من غير مانع إعلانات. السكريبت ده بيوجّه الدومين لعنوان Cloudflare شغّال، عن طريق سطر في ملف `hosts` (محتاج صلاحية Administrator):

```powershell
.\tools\fix-blocked-sites.ps1 rm.freex2line.online
```

وعشان ترجّع كل حاجة زي ما كانت:

```powershell
.\tools\fix-blocked-sites.ps1 -Undo
```

---

## حدود لازم تعرفها
- إعلانات **يوتيوب وفيسبوك وإنستجرام** جوه تطبيقاتهم مش بتتشال، لأنها جاية من نفس السيرفرات اللي جاي منها المحتوى. ده حد في أي مانع إعلانات شغّال بالـDNS.
- الآيفون مش بيسمح بتسطيب APK.
- لو زرار في موقع (مش لينك) بيفتح صفحة مهمة على موقع تاني، وضع الإبادة ممكن يقفلها. ساعتها اقفل الوضع على الموقع ده من الأيقونة.

---

## للمطوّرين

```
AdRaid/
├─ extension/        إضافة Chrome/Edge (Manifest V3)
│  ├─ background.js  القواعد، تسجيل السكريبتات، صياد التابات
│  ├─ content/       antiwall (ضد كشف المانع)، strict (النوافذ المنبثقة)، cosmetic.css
│  └─ popup/         واجهة الإضافة
├─ android/          تطبيق الأندرويد (Java، من غير Gradle)
│  └─ app/src/…      VpnService + محرّك DNS + Cloudflare rescue
├─ shared/ad-domains.txt   القايمة المدمجة (مصدر واحد للاتنين)
├─ shared/ad-patterns.txt  أنماط للدومينات اللي بتتغير أرقامها
└─ tools/            build.js، fix-blocked-sites.ps1
```

```powershell
node tools/build.js          # القواعد والأيقونات وقايمة الأندرويد من shared/ad-domains.txt
.\android\build-apk.ps1      # يبني android/AdRaid.apk (محتاج JDK 17 + Android SDK 35)
```

أول مرة تبني فيها الـAPK هيتعمل `android/adraid.keystore`. **خلّي منه نسخة احتياطية**، لأن من غيره مش هتقدر تطلّع تحديث يتسطّب فوق النسخة القديمة. ومش بيترفع على الريبو.

---

<a name="english"></a>
## English

**AdRaid** is an ad blocker ("Raid, but for ads") with two parts:

- **Browser extension (Chrome/Edge, MV3):** network blocking via `declarativeNetRequest`. Blocked scripts and fetches are redirected to a harmless stand-in that weighs as much as the real `gpt.js`, so size-based anti-adblock checks pass. It also stubs common detector globals, kills "disable your ad blocker" walls (SweetAlert and overlays), and runs a strict pop-up/pop-under guard on every site, with login, payment and share pop-ups allowed and a per-site off switch.
- **Android app:** a local DNS-only VPN (no traffic leaves through third-party servers) that answers ad domains with `0.0.0.0` across all apps. It also has a "Cloudflare rescue": if an ISP can't reach a site's Cloudflare IPs, it swaps in a reachable one.

Download from [Releases](https://github.com/ahmedtika3010-bit/AdRaid/releases/latest). MIT licensed.
