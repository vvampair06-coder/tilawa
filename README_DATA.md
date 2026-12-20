# بيانات تطبيق تلاوة — ما تضع يدويا
## نص القرآن (إلزامي، لا يُولَّد أبدا)
- `app/src/main/assets/quran/warsh.json` و `hafs.json`: مصفوفة JSON، كل عنصر:
  `{"surah":1,"ayah":1,"text":"...","page":1,"juz":1,"hizb":1,"sajda":false}`
- المضمّن حاليا: حفص العثماني من Tanzil عبر AlQuran Cloud (quran-uthmani)، وورش من fawazahmed0 Quran API (ara-quranwarsh)، كلاهما 114 سورة/6236 آية متحقق. لاستبدالهما ضع ملفيك بنفس الصيغة والمسار.
- إن غاب ملف الرواية تظهر شاشة «ملف ناقص» ولا يُعرض نص رواية أخرى.
## الخطوط
- `app/src/main/res/font/`: حاليا scheherazade.ttf (ورش)، amiri.ttf (حفص)، notonaskh.ttf (نسخ). لخط مجمع الملك فهد ضع ملفاته هنا وغيّر الربط في Theme.kt (warshFont/hafsFont). لا يُخلط خط رواية مع أخرى.
## الصوت
- `app/src/main/assets/audio/reciters.json`: لكل قارئ `riwaya` و `urlTemplate` فيه `{global}` (رقم الآية العام 1..6236) أو `{surah}`/`{ayah}` بصيغة 3 أرقام. حفص: العفاسي مضمّن. ورش: ضع روابط ياسين الجزائري/عبد الباسط ورش/الحصري ورش هنا — القوالب فارغة عمدا حتى تضع مصدرا موثوقا.
## التفسير والترجمة
- `assets/tafsir/tafsir.json` (الميسر، مضمّن من AlQuran Cloud ar.muyassar) و `translation_en.json` (Saheeh International) و `translation_fr.json` (اختياري، غير مضمّن): مصفوفة `[surah, ayah, "text"]`.
## الأذكار
- `assets/adhkar/adhkar.json`: `[{"category":"الصباح","text":"...","count":3}]`. المضمّن نص تجريبي قصير فقط؛ المصدر يجب أن يكون كتابا موثوقا تراجعه بنفسك قبل النشر.
