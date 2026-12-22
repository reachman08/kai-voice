package com.kaivoice.app;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** 지원 언어 목록과 UI 문구 번역 (핵심 문구: 한국어/영어/일본어/미얀마어/중국어/스페인어/프랑스어/독일어, 그 외 영어 폴백) */
public class Lang {
    public static class Entry {
        public final String tag;      // BCP47, "auto"면 폰 언어
        public final String nativeName;
        public final String englishName;
        Entry(String t, String n, String e) { tag = t; nativeName = n; englishName = e; }
    }

    public static final Entry[] ENTRIES = {
        new Entry("auto", "자동 (폰 언어)", "Auto (phone language)"),
        new Entry("ko-KR", "한국어", "Korean"),
        new Entry("en-US", "English", "English"),
        new Entry("ja-JP", "日本語", "Japanese"),
        new Entry("zh-CN", "中文 (简体)", "Chinese (Simplified)"),
        new Entry("zh-TW", "中文 (繁體)", "Chinese (Traditional)"),
        new Entry("es-ES", "Español", "Spanish"),
        new Entry("fr-FR", "Français", "French"),
        new Entry("de-DE", "Deutsch", "German"),
        new Entry("pt-BR", "Português", "Portuguese"),
        new Entry("ru-RU", "Русский", "Russian"),
        new Entry("ar-SA", "العربية", "Arabic"),
        new Entry("hi-IN", "हिन्दी", "Hindi"),
        new Entry("vi-VN", "Tiếng Việt", "Vietnamese"),
        new Entry("id-ID", "Bahasa Indonesia", "Indonesian"),
        new Entry("th-TH", "ไทย", "Thai"),
        new Entry("my-MM", "မြန်မာ", "Burmese"),
        new Entry("fil-PH", "Filipino", "Filipino"),
        new Entry("tr-TR", "Türkçe", "Turkish"),
        new Entry("it-IT", "Italiano", "Italian"),
        new Entry("nl-NL", "Nederlands", "Dutch"),
        new Entry("pl-PL", "Polski", "Polish"),
        new Entry("uk-UA", "Українська", "Ukrainian"),
        new Entry("bn-BD", "বাংলা", "Bengali"),
        new Entry("ur-PK", "اردو", "Urdu"),
        new Entry("fa-IR", "فارسی", "Persian"),
        new Entry("ms-MY", "Bahasa Melayu", "Malay"),
    };

    /** 실제 사용할 Locale (auto면 폰 언어) */
    public static Locale localeFor(String tag) {
        if (tag == null || "auto".equals(tag)) return Locale.getDefault();
        return Locale.forLanguageTag(tag);
    }

    public static String effectiveTag(String tag) {
        Locale l = localeFor(tag);
        String t = l.toLanguageTag();
        return t.isEmpty() ? "en-US" : t;
    }

    /** 사용자가 언어를 직접 골랐는지 (auto가 아니면 그 언어로 고정, 5.3) */
    public static boolean isExplicit(String tag) {
        return tag != null && !"auto".equals(tag);
    }

    public static String englishNameFor(String tag) {
        String eff = effectiveTag(tag);
        for (Entry e : ENTRIES) if (e.tag.equals(eff)) return e.englishName;
        String lang = localeFor(tag).getLanguage();
        for (Entry e : ENTRIES) if (e.tag.startsWith(lang + "-")) return e.englishName;
        String name = localeFor(tag).getDisplayLanguage(Locale.ENGLISH);
        return name.isEmpty() ? "English" : name;
    }

    public static String nativeNameFor(String tag) {
        for (Entry e : ENTRIES) if (e.tag.equals(tag)) return e.nativeName;
        return tag;
    }


    // ---- 4.9: 모든 언어 인식률 ----
    /** 앱 이름은 어느 언어로 말해도 원래 이름 그대로 나오는 경우가 많아 공통으로 힌트를 준다 */
    private static final String[] APP_NAMES = {
        "YouTube", "Google", "Chrome", "LINE", "KaiVoice", "WhatsApp", "Instagram",
        "Facebook", "TikTok", "Spotify", "Netflix", "Gmail", "Google Maps", "Zoom", "Telegram"
    };

    /** 언어별 흔한 명령·앱 이름 힌트 (EXTRA_BIASING_STRINGS). 지원 기기에서만 동작한다. */
    private static final Map<String, String[]> BIAS = new HashMap<>();
    static {
        BIAS.put("ko", new String[]{"일시정지","일시정지해줘","멈춰","정지","유튜브","카카오톡","네이버","구글","크롬","라인","설정","열어줘","닫아줘",
            "검색해줘","재생해줘","멈춰줘","보여줘","전화해줘","메시지","사진","음악","동영상","볼륨","밝기",
            // 8.1: 한국어 명령 어휘/횟수 표현 힌트 강화
            "검색창","아래로 내려","아래로 내려줘","위로 올려","위로 올려줘",
            "조금만 내려","조금만 올려","살짝 내려","살짝 올려",
            "조금만 내려줘","조금만 올려줘","살짝 내려줘","살짝 올려줘",
            "위로 조금만 올려","아래로 조금만 내려",
            "두번","세번","두 칸","세 칸","홈 화면","뒤로 가기",
            "스킵 버튼","가운데 영상","앞에 보이는 화면","스크롤",
            "종료","그만","예","아니오","결제","구매","삭제","전송","보내기","송금"});
        BIAS.put("en", new String[]{"open","close","search","play","pause","stop","show me","call","message",
            "photo","music","video","volume","brightness","settings","yes","no","pay","buy","delete","send"});
        BIAS.put("ja", new String[]{"一時停止","止めて","ユーチューブ","ライン","設定","開いて","閉じて","検索して","再生して",
            "止めて","見せて","電話して","メッセージ","写真","音楽","動画","音量","明るさ","終了","はい","いいえ",
            "支払い","購入","削除","送信"});
        BIAS.put("zh", new String[]{"打开","关闭","搜索","播放","暂停","停止","给我看","打电话","消息","照片",
            "音乐","视频","音量","亮度","设置","结束","是","否","付款","购买","删除","发送","微信","抖音"});
        BIAS.put("es", new String[]{"abre","cierra","busca","reproduce","pausa","para","muéstrame","llama",
            "mensaje","foto","música","video","volumen","brillo","ajustes","sí","no","pagar","comprar","borrar","enviar"});
        BIAS.put("fr", new String[]{"ouvre","ferme","cherche","lis","pause","arrête","montre-moi","appelle",
            "message","photo","musique","vidéo","volume","luminosité","réglages","oui","non","payer","acheter","supprimer","envoyer"});
        BIAS.put("de", new String[]{"öffne","schließe","suche","spiele","Pause","Stopp","zeig mir","rufe an",
            "Nachricht","Foto","Musik","Video","Lautstärke","Helligkeit","Einstellungen","ja","nein",
            "bezahlen","kaufen","löschen","senden"});
        BIAS.put("pt", new String[]{"abre","fecha","pesquisa","toca","pausa","para","mostra","liga","mensagem",
            "foto","música","vídeo","volume","brilho","configurações","sim","não","pagar","comprar","apagar","enviar"});
        BIAS.put("ru", new String[]{"открой","закрой","найди","включи","пауза","стоп","покажи","позвони",
            "сообщение","фото","музыка","видео","громкость","яркость","настройки","да","нет",
            "оплатить","купить","удалить","отправить"});
        BIAS.put("ar", new String[]{"افتح","أغلق","ابحث","شغّل","إيقاف","توقف","أرني","اتصل","رسالة","صورة",
            "موسيقى","فيديو","الصوت","السطوع","الإعدادات","نعم","لا","ادفع","اشتري","احذف","أرسل"});
        BIAS.put("hi", new String[]{"खोलो","बंद करो","खोजो","चलाओ","रोको","दिखाओ","कॉल करो","संदेश","फोटो",
            "संगीत","वीडियो","आवाज़","चमक","सेटिंग","हाँ","नहीं","भुगतान","खरीदो","हटाओ","भेजो"});
        BIAS.put("vi", new String[]{"mở","đóng","tìm kiếm","phát","tạm dừng","dừng","cho xem","gọi điện",
            "tin nhắn","ảnh","nhạc","video","âm lượng","độ sáng","cài đặt","có","không",
            "thanh toán","mua","xóa","gửi","Zalo"});
        BIAS.put("id", new String[]{"buka","tutup","cari","putar","jeda","berhenti","tampilkan","telepon",
            "pesan","foto","musik","video","volume","kecerahan","pengaturan","ya","tidak",
            "bayar","beli","hapus","kirim"});
        BIAS.put("ms", new String[]{"buka","tutup","cari","mainkan","jeda","berhenti","tunjukkan","telefon",
            "mesej","foto","muzik","video","kelantangan","kecerahan","tetapan","ya","tidak",
            "bayar","beli","padam","hantar"});
        BIAS.put("th", new String[]{"เปิด","ปิด","ค้นหา","เล่น","หยุดชั่วคราว","หยุด","แสดงให้ดู","โทร",
            "ข้อความ","รูปภาพ","เพลง","วิดีโอ","เสียง","ความสว่าง","การตั้งค่า","ใช่","ไม่",
            "จ่ายเงิน","ซื้อ","ลบ","ส่ง"});
        BIAS.put("my", new String[]{"ဖွင့်ပါ","ပိတ်ပါ","ရှာပါ","ဖွင့်ပြပါ","ရပ်ပါ","ပြပါ","ဖုန်းခေါ်ပါ",
            "စာတို","ဓာတ်ပုံ","သီချင်း","ဗီဒီယို","အသံ","အလင်း","ဆက်တင်","ဟုတ်ကဲ့","မဟုတ်ဘူး",
            "ငွေပေးပါ","ဝယ်ပါ","ဖျက်ပါ","ပို့ပါ"});
        BIAS.put("fil", new String[]{"buksan","isara","hanapin","i-play","i-pause","itigil","ipakita","tawagan",
            "mensahe","larawan","musika","video","volume","liwanag","settings","oo","hindi",
            "bayaran","bilhin","burahin","ipadala"});
        BIAS.put("tr", new String[]{"aç","kapat","ara","oynat","duraklat","dur","göster","ara beni","mesaj",
            "fotoğraf","müzik","video","ses","parlaklık","ayarlar","evet","hayır","öde","satın al","sil","gönder"});
        BIAS.put("it", new String[]{"apri","chiudi","cerca","riproduci","pausa","ferma","mostrami","chiama",
            "messaggio","foto","musica","video","volume","luminosità","impostazioni","sì","no",
            "paga","acquista","elimina","invia"});
        BIAS.put("nl", new String[]{"open","sluit","zoek","speel af","pauzeer","stop","laat zien","bel",
            "bericht","foto","muziek","video","volume","helderheid","instellingen","ja","nee",
            "betalen","kopen","verwijderen","verzenden"});
        BIAS.put("pl", new String[]{"otwórz","zamknij","szukaj","odtwórz","pauza","stop","pokaż","zadzwoń",
            "wiadomość","zdjęcie","muzyka","wideo","głośność","jasność","ustawienia","tak","nie",
            "zapłać","kup","usuń","wyślij"});
        BIAS.put("uk", new String[]{"відкрий","закрий","знайди","увімкни","пауза","стоп","покажи","зателефонуй",
            "повідомлення","фото","музика","відео","гучність","яскравість","налаштування","так","ні",
            "оплатити","купити","видалити","надіслати"});
        BIAS.put("bn", new String[]{"খোলো","বন্ধ করো","খুঁজো","চালাও","থামাও","দেখাও","কল করো","বার্তা","ছবি",
            "গান","ভিডিও","শব্দ","উজ্জ্বলতা","সেটিংস","হ্যাঁ","না","পেমেন্ট","কিনো","মুছে ফেলো","পাঠাও"});
        BIAS.put("ur", new String[]{"کھولو","بند کرو","تلاش کرو","چلاؤ","روکو","دکھاؤ","کال کرو","پیغام","تصویر",
            "موسیقی","ویڈیو","آواز","روشنی","ترتیبات","ہاں","نہیں","ادائیگی","خریدو","حذف کرو","بھیجو"});
        BIAS.put("fa", new String[]{"باز کن","ببند","جستجو کن","پخش کن","مکث","توقف","نشان بده","تماس بگیر",
            "پیام","عکس","موسیقی","ویدیو","صدا","روشنایی","تنظیمات","بله","نه","پرداخت","بخر","حذف کن","بفرست"});
    }

    /** 선택 언어(+감지 언어)의 명령 힌트 + 공통 앱 이름. 중복 제거, 최대 60개. */
    public static ArrayList<String> biasingStringsFor(String tag, String detectedTag) {
        LinkedHashSet<String> out = new LinkedHashSet<>();
        String[] main = BIAS.get(localeFor(tag).getLanguage());
        if (main != null) for (String w : main) out.add(w);
        if (detectedTag != null && !detectedTag.isEmpty()) {
            String[] det = BIAS.get(Locale.forLanguageTag(detectedTag).getLanguage());
            if (det != null) for (String w : det) out.add(w);
        }
        for (String w : APP_NAMES) out.add(w);
        ArrayList<String> list = new ArrayList<>(out);
        return list.size() > 60 ? new ArrayList<>(list.subList(0, 60)) : list;
    }

    /** 언어 자동 감지가 고를 수 있는 언어 목록: 선택/폰 언어를 맨 앞에, 나머지는 지원 언어 전부 */
    public static ArrayList<String> detectionAllowedTags(String tag) {
        LinkedHashSet<String> out = new LinkedHashSet<>();
        out.add(effectiveTag(tag));
        for (Entry e : ENTRIES) if (!"auto".equals(e.tag)) out.add(e.tag);
        return new ArrayList<>(out);
    }

    /** 감지된 언어 태그를 사람이 읽는 이름으로 (예: မြန်မာ · Burmese (my-MM)) */
    public static String displayNameForTag(String tag) {
        if (tag == null || tag.isEmpty()) return "";
        for (Entry e : ENTRIES) {
            if (e.tag.equals(tag)) return e.nativeName + " · " + e.englishName + " (" + tag + ")";
        }
        Locale l = Locale.forLanguageTag(tag);
        String name = l.getDisplayLanguage(Locale.ENGLISH);
        return (name.isEmpty() ? tag : name) + " (" + tag + ")";
    }

    /**
     * 언어별 침묵 대기 시간 {완전 침묵, 가능 침묵, 최소 길이} (ms).
     * 미얀마어·태국어·베트남어처럼 인식기가 말을 일찍 끊기 쉬운 언어는 더 기다리고,
     * 예/아니오 대답이 긴 언어(미얀마어 등)도 확인 대답을 조금 더 기다린다.
     */
    public static int[] silenceMillis(String tag, boolean confirming) {
        String lang = localeFor(tag).getLanguage();
        boolean slow = lang.equals("my") || lang.equals("th") || lang.equals("vi")
                || lang.equals("ar") || lang.equals("hi") || lang.equals("bn")
                || lang.equals("ur") || lang.equals("fa") || lang.equals("km");
        // 5.9: 말하는 도중 잠깐 쉬어도 끊기지 않게 침묵 대기를 더 길게 잡는다.
        if (confirming) return slow ? new int[]{2200, 1600, 600} : new int[]{1800, 1300, 500};
        return slow ? new int[]{4200, 3400, 1000} : new int[]{3600, 2800, 1000};
    }

    /** 공백 없이 쓰는 언어(중국어·일본어·태국어·미얀마어 등)는 짧은 명령 판정을 글자 수로만 하면 불리하다 */
    public static boolean noSpaceScript(String tag) {
        String lang = localeFor(tag).getLanguage();
        return lang.equals("zh") || lang.equals("ja") || lang.equals("th")
                || lang.equals("my") || lang.equals("km") || lang.equals("lo");
    }

    // ---- UI 문구 ----
    private static final Map<String, Map<String, String>> STR = new HashMap<>();
    private static void put(String lang, String key, String val) {
        Map<String, String> m = STR.get(lang);
        if (m == null) { m = new HashMap<>(); STR.put(lang, m); }
        m.put(key, val);
    }
    static {
        // key: subtitle,status,ready,listening,thinking,running,voice_cmd,stop_btn,start_btn,
        // text_cmd,run,hint,log,history,settings,a11y_on,a11y_off,a11y_btn,language,api_key,save_key,
        // key_hint,footer,done,stopped,confirm_title,confirm_msg,yes,no,not_heard,need_key,need_a11y
        String[][] ko = {
            {"subtitle","말로 시키면 AI가 폰을 조작해 드려요"},{"status","지금 상태"},
            {"ready","준비됐어요. 말씀하세요."},{"listening","🎧 듣는 중이에요. 말씀하세요."},
            {"thinking","🤔 생각 중이에요..."},{"running","▶️ 실행 중이에요..."},
            {"voice_cmd","음성 명령 (자동으로 들어요)"},{"stop_btn","⏹  듣기 멈추기"},
            {"start_btn","🎤  다시 듣기 시작"},{"text_cmd","글자로 명령하기 (보조)"},
            {"run","실행하기"},{"hint","예: \"유튜브 열어서 BTS 검색해줘\"  ·  끝낼 때는 \"종료\"라고 말하세요"},
            {"log","실행 과정"},{"history","지난 명령"},{"settings","설정"},
            {"a11y_on","✅ 화면 조작 기능: 켜져 있어요"},{"a11y_off","⚠️ 화면 조작 기능: 꺼져 있어요 (아래 버튼에서 켜주세요)"},
            {"a11y_btn","접근성 설정 열기"},{"language","언어 / Language"},
            {"api_key","Gemini API 키"},{"save_key","키 저장하기"},
            {"key_hint","키는 이 폰에만 저장되고, 다른 곳으로 보내지 않아요."},
            {"footer","결제·삭제·전송 같은 위험한 동작은 실행 전에 음성으로 꼭 물어봐요."},
            {"done","완료했어요."},{"stopped","듣기를 멈췄어요. 다시 시작하려면 버튼을 누르세요."},
            {"confirm_title","⚠️ 확인이 필요해요"},{"confirm_msg","위험할 수 있는 동작이에요. 실행할까요? \"예\" 또는 \"아니오\"라고 말하세요."},
            {"yes","실행하기"},{"no","취소"},{"not_heard","잘 못 들었어요. 다시 말씀해 주세요."},
            {"need_key","⚠️ API 키가 필요해요. 아래 설정에서 넣어주세요."},
            {"need_a11y","⚠️ 접근성 설정에서 KaiVoice을 켜주세요."},
            {"saved","저장했어요."},{"lang_saved","언어를 바꿨어요."},
        };
        String[][] en = {
            {"subtitle","Just speak — AI operates your phone for you"},{"status","Status"},
            {"ready","Ready. Please speak."},{"listening","🎧 Listening… please speak."},
            {"thinking","🤔 Thinking…"},{"running","▶️ Working…"},
            {"voice_cmd","Voice command (listens automatically)"},{"stop_btn","⏹  Stop listening"},
            {"start_btn","🎤  Start listening again"},{"text_cmd","Type a command (backup)"},
            {"run","Run"},{"hint","e.g. \"Open YouTube and search BTS\" · Say \"stop\" to finish"},
            {"log","Progress"},{"history","Past commands"},{"settings","Settings"},
            {"a11y_on","✅ Screen control: ON"},{"a11y_off","⚠️ Screen control: OFF (turn it on below)"},
            {"a11y_btn","Open accessibility settings"},{"language","Language / 언어"},
            {"api_key","Gemini API key"},{"save_key","Save key"},
            {"key_hint","The key is stored only on this phone."},
            {"footer","Risky actions like payment, delete or send always ask by voice first."},
            {"done","Done."},{"stopped","Stopped listening. Tap the button to start again."},
            {"confirm_title","⚠️ Confirmation needed"},{"confirm_msg","This may be risky. Shall I do it? Say \"yes\" or \"no\"."},
            {"yes","Do it"},{"no","Cancel"},{"not_heard","I didn't catch that. Please say it again."},
            {"need_key","⚠️ API key needed. Add it in Settings below."},
            {"need_a11y","⚠️ Turn on KaiVoice in accessibility settings."},
            {"saved","Saved."},{"lang_saved","Language changed."},
        };
        String[][] ja = {
            {"subtitle","話しかけるだけでAIがスマホを操作します"},{"status","現在の状態"},
            {"ready","準備できました。話してください。"},{"listening","🎧 聞いています。話してください。"},
            {"thinking","🤔 考えています…"},{"running","▶️ 実行しています…"},
            {"voice_cmd","音声コマンド（自動で聞きます）"},{"stop_btn","⏹  聞くのを止める"},
            {"start_btn","🎤  もう一度聞く"},{"text_cmd","文字で命令（補助）"},
            {"run","実行する"},{"hint","例：「YouTubeを開いてBTSを検索して」・終わるときは「終了」と言ってください"},
            {"log","実行の様子"},{"history","過去の命令"},{"settings","設定"},
            {"a11y_on","✅ 画面操作：オン"},{"a11y_off","⚠️ 画面操作：オフ（下のボタンでオンに）"},
            {"a11y_btn","ユーザー補助設定を開く"},{"language","言語 / Language"},
            {"api_key","Gemini APIキー"},{"save_key","キーを保存"},
            {"key_hint","キーはこのスマホにだけ保存されます。"},
            {"footer","支払い・削除・送信などの危険な操作は、実行前に音声で確認します。"},
            {"done","完了しました。"},{"stopped","聞くのを止めました。再開はボタンを押してください。"},
            {"confirm_title","⚠️ 確認が必要です"},{"confirm_msg","危険な操作かもしれません。実行しますか？「はい」か「いいえ」と言ってください。"},
            {"yes","実行する"},{"no","キャンセル"},{"not_heard","聞き取れませんでした。もう一度言ってください。"},
            {"need_key","⚠️ APIキーが必要です。下の設定で入力してください。"},
            {"need_a11y","⚠️ ユーザー補助設定でKaiVoiceをオンにしてください。"},
            {"saved","保存しました。"},{"lang_saved","言語を変更しました。"},
        };
        String[][] my = {
            {"subtitle","ပြောလိုက်ရုံနဲ့ AI က ဖုန်းကို သုံးပေးပါမယ်"},{"status","ယခုအခြေအနေ"},
            {"ready","အဆင်သင့်ဖြစ်ပါပြီ။ ပြောပါ။"},{"listening","🎧 နားထောင်နေပါတယ်။ ပြောပါ။"},
            {"thinking","🤔 စဉ်းစားနေပါတယ်…"},{"running","▶️ လုပ်ဆောင်နေပါတယ်…"},
            {"voice_cmd","အသံအမိန့် (အလိုအလျောက် နားထောင်ပါတယ်)"},{"stop_btn","⏹  နားထောင်ခြင်း ရပ်ရန်"},
            {"start_btn","🎤  ပြန်နားထောင်ရန်"},{"text_cmd","စာရိုက်၍ အမိန့်ပေးရန် (အရန်)"},
            {"run","လုပ်ဆောင်ရန်"},{"hint","ဥပမာ - \"YouTube ဖွင့်ပြီး BTS ရှာပေးပါ\" · ပြီးဆုံးရန် \"ရပ်ပါ\" ဟုပြောပါ"},
            {"log","လုပ်ဆောင်မှု အဆင့်များ"},{"history","ယခင်အမိန့်များ"},{"settings","ဆက်တင်"},
            {"a11y_on","✅ မျက်နှာပြင် ထိန်းချုပ်မှု - ဖွင့်ထားပါတယ်"},{"a11y_off","⚠️ မျက်နှာပြင် ထိန်းချုပ်မှု - ပိတ်ထားပါတယ် (အောက်ခလုတ်တွင် ဖွင့်ပါ)"},
            {"a11y_btn","Accessibility ဆက်တင် ဖွင့်ရန်"},{"language","ဘာသာစကား / Language"},
            {"api_key","Gemini API key"},{"save_key","Key သိမ်းရန်"},
            {"key_hint","Key ကို ဒီဖုန်းတွင်သာ သိမ်းထားပါတယ်။"},
            {"footer","ငွေပေးချေခြင်း၊ ဖျက်ခြင်း၊ ပို့ခြင်းကဲ့သို့ အန္တရာယ်ရှိသော လုပ်ဆောင်ချက်များကို မလုပ်မီ အသံဖြင့် မေးပါမယ်။"},
            {"done","ပြီးပါပြီ။"},{"stopped","နားထောင်ခြင်း ရပ်လိုက်ပါပြီ။ ပြန်စရန် ခလုတ်နှိပ်ပါ။"},
            {"confirm_title","⚠️ အတည်ပြုရန် လိုအပ်ပါတယ်"},{"confirm_msg","အန္တရာယ်ရှိနိုင်သော လုပ်ဆောင်ချက်ဖြစ်ပါတယ်။ လုပ်ဆောင်ရမလား? \"ဟုတ်ကဲ့\" သို့မဟုတ် \"မဟုတ်ဘူး\" ဟုပြောပါ။"},
            {"yes","လုပ်ဆောင်ရန်"},{"no","မလုပ်တော့ပါ"},{"not_heard","မကြားလိုက်ပါ။ ပြန်ပြောပေးပါ။"},
            {"need_key","⚠️ API key လိုအပ်ပါတယ်။ အောက် ဆက်တင်တွင် ထည့်ပါ။"},
            {"need_a11y","⚠️ Accessibility ဆက်တင်တွင် KaiVoice ကို ဖွင့်ပါ။"},
            {"saved","သိမ်းပြီးပါပြီ။"},{"lang_saved","ဘာသာစကား ပြောင်းပြီးပါပြီ။"},
        };
        String[][] zh = {
            {"subtitle","开口说话，AI 帮您操作手机"},{"status","当前状态"},
            {"ready","准备好了，请说话。"},{"listening","🎧 正在听，请说话。"},
            {"thinking","🤔 思考中…"},{"running","▶️ 执行中…"},
            {"voice_cmd","语音命令（自动聆听）"},{"stop_btn","⏹  停止聆听"},
            {"start_btn","🎤  重新开始聆听"},{"text_cmd","打字命令（备用）"},
            {"run","执行"},{"hint","例如：“打开YouTube搜索BTS”· 说“结束”停止"},
            {"log","执行过程"},{"history","历史命令"},{"settings","设置"},
            {"a11y_on","✅ 屏幕操作：已开启"},{"a11y_off","⚠️ 屏幕操作：已关闭（在下方开启）"},
            {"a11y_btn","打开无障碍设置"},{"language","语言 / Language"},
            {"api_key","Gemini API 密钥"},{"save_key","保存密钥"},
            {"key_hint","密钥只保存在这台手机上。"},
            {"footer","付款、删除、发送等危险操作会先语音确认。"},
            {"done","完成。"},{"stopped","已停止聆听。点按钮重新开始。"},
            {"confirm_title","⚠️ 需要确认"},{"confirm_msg","这可能是危险操作。要执行吗？请说“是”或“否”。"},
            {"yes","执行"},{"no","取消"},{"not_heard","没听清，请再说一次。"},
            {"need_key","⚠️ 需要 API 密钥，请在下方设置中添加。"},
            {"need_a11y","⚠️ 请在无障碍设置中开启 KaiVoice。"},
            {"saved","已保存。"},{"lang_saved","语言已更改。"},
        };
        String[][] es = {
            {"subtitle","Habla y la IA usa tu teléfono por ti"},{"status","Estado"},
            {"ready","Listo. Habla, por favor."},{"listening","🎧 Escuchando… habla, por favor."},
            {"thinking","🤔 Pensando…"},{"running","▶️ Trabajando…"},
            {"voice_cmd","Comando de voz (escucha automática)"},{"stop_btn","⏹  Dejar de escuchar"},
            {"start_btn","🎤  Escuchar de nuevo"},{"text_cmd","Escribir comando (respaldo)"},
            {"run","Ejecutar"},{"hint","Ej.: \"Abre YouTube y busca BTS\" · Di \"parar\" para terminar"},
            {"log","Progreso"},{"history","Comandos anteriores"},{"settings","Ajustes"},
            {"a11y_on","✅ Control de pantalla: ACTIVADO"},{"a11y_off","⚠️ Control de pantalla: DESACTIVADO"},
            {"a11y_btn","Abrir ajustes de accesibilidad"},{"language","Idioma / Language"},
            {"api_key","Clave API de Gemini"},{"save_key","Guardar clave"},
            {"key_hint","La clave se guarda solo en este teléfono."},
            {"footer","Acciones riesgosas como pagar, borrar o enviar siempre preguntan por voz."},
            {"done","Hecho."},{"stopped","Dejé de escuchar. Toca el botón para empezar de nuevo."},
            {"confirm_title","⚠️ Confirmación necesaria"},{"confirm_msg","Esto puede ser riesgoso. ¿Lo hago? Di \"sí\" o \"no\"."},
            {"yes","Hacerlo"},{"no","Cancelar"},{"not_heard","No te entendí. Repítelo, por favor."},
            {"need_key","⚠️ Se necesita la clave API. Añádela en Ajustes."},
            {"need_a11y","⚠️ Activa KaiVoice en accesibilidad."},
            {"saved","Guardado."},{"lang_saved","Idioma cambiado."},
        };
        String[][] fr = {
            {"subtitle","Parlez, l'IA utilise votre téléphone pour vous"},{"status","État"},
            {"ready","Prêt. Parlez, s'il vous plaît."},{"listening","🎧 J'écoute… parlez, s'il vous plaît."},
            {"thinking","🤔 Je réfléchis…"},{"running","▶️ En cours…"},
            {"voice_cmd","Commande vocale (écoute automatique)"},{"stop_btn","⏹  Arrêter d'écouter"},
            {"start_btn","🎤  Écouter à nouveau"},{"text_cmd","Taper une commande (secours)"},
            {"run","Exécuter"},{"hint","Ex. : « Ouvre YouTube et cherche BTS » · Dites « stop » pour finir"},
            {"log","Progression"},{"history","Commandes passées"},{"settings","Réglages"},
            {"a11y_on","✅ Contrôle de l'écran : ACTIVÉ"},{"a11y_off","⚠️ Contrôle de l'écran : DÉSACTIVÉ"},
            {"a11y_btn","Ouvrir les réglages d'accessibilité"},{"language","Langue / Language"},
            {"api_key","Clé API Gemini"},{"save_key","Enregistrer la clé"},
            {"key_hint","La clé reste uniquement sur ce téléphone."},
            {"footer","Les actions risquées (payer, supprimer, envoyer) demandent toujours par la voix."},
            {"done","Terminé."},{"stopped","J'ai arrêté d'écouter. Touchez le bouton pour recommencer."},
            {"confirm_title","⚠️ Confirmation requise"},{"confirm_msg","Ceci peut être risqué. Je le fais ? Dites « oui » ou « non »."},
            {"yes","Le faire"},{"no","Annuler"},{"not_heard","Je n'ai pas compris. Répétez, s'il vous plaît."},
            {"need_key","⚠️ Clé API requise. Ajoutez-la dans les Réglages."},
            {"need_a11y","⚠️ Activez KaiVoice dans l'accessibilité."},
            {"saved","Enregistré."},{"lang_saved","Langue changée."},
        };
        String[][] de = {
            {"subtitle","Sprich einfach — die KI bedient dein Handy"},{"status","Status"},
            {"ready","Bereit. Bitte sprich."},{"listening","🎧 Ich höre zu… bitte sprich."},
            {"thinking","🤔 Ich denke nach…"},{"running","▶️ Ich arbeite…"},
            {"voice_cmd","Sprachbefehl (hört automatisch zu)"},{"stop_btn","⏹  Zuhören stoppen"},
            {"start_btn","🎤  Wieder zuhören"},{"text_cmd","Befehl tippen (Ersatz)"},
            {"run","Ausführen"},{"hint","z. B. „Öffne YouTube und suche BTS“ · Sage „Stopp“ zum Beenden"},
            {"log","Fortschritt"},{"history","Frühere Befehle"},{"settings","Einstellungen"},
            {"a11y_on","✅ Bildschirmsteuerung: AN"},{"a11y_off","⚠️ Bildschirmsteuerung: AUS"},
            {"a11y_btn","Bedienungshilfen öffnen"},{"language","Sprache / Language"},
            {"api_key","Gemini API-Schlüssel"},{"save_key","Schlüssel speichern"},
            {"key_hint","Der Schlüssel bleibt nur auf diesem Handy."},
            {"footer","Riskante Aktionen wie Bezahlen, Löschen oder Senden fragen immer per Stimme."},
            {"done","Fertig."},{"stopped","Zuhören gestoppt. Tippe auf die Schaltfläche, um neu zu starten."},
            {"confirm_title","⚠️ Bestätigung nötig"},{"confirm_msg","Das könnte riskant sein. Soll ich es tun? Sage „ja“ oder „nein“."},
            {"yes","Tun"},{"no","Abbrechen"},{"not_heard","Nicht verstanden. Bitte wiederhole es."},
            {"need_key","⚠️ API-Schlüssel nötig. In den Einstellungen hinzufügen."},
            {"need_a11y","⚠️ KaiVoice in den Bedienungshilfen einschalten."},
            {"saved","Gespeichert."},{"lang_saved","Sprache geändert."},
        };
        for (String[] p : ko) put("ko", p[0], p[1]);
        for (String[] p : en) put("en", p[0], p[1]);
        for (String[] p : ja) put("ja", p[0], p[1]);
        for (String[] p : my) put("my", p[0], p[1]);
        for (String[] p : zh) put("zh", p[0], p[1]);
        for (String[] p : es) put("es", p[0], p[1]);
        for (String[] p : fr) put("fr", p[0], p[1]);
        for (String[] p : de) put("de", p[0], p[1]);

        // 말풍선 문구
        put("ko", "chat", "대화");
        put("ko", "overlay_btn", "💬 다른 앱 위에 말풍선 표시 허용하기");
        put("ko", "overlay_on", "✅ 말풍선 오버레이: 켜져 있어요");
        put("ko", "overlay_off", "💬 말풍선 오버레이: 꺼져 있어요 (허용하면 다른 앱 위에도 떠요)");
        put("en", "chat", "Conversation");
        put("en", "overlay_btn", "💬 Allow chat bubble over other apps");
        put("en", "overlay_on", "✅ Bubble overlay: ON");
        put("en", "overlay_off", "💬 Bubble overlay: OFF (allow it to float over other apps)");
        put("ja", "chat", "会話");
        put("ja", "overlay_btn", "💬 他のアプリの上に吹き出しを表示");
        put("ja", "overlay_on", "✅ 吹き出しオーバーレイ：オン");
        put("ja", "overlay_off", "💬 吹き出しオーバーレイ：オフ");
        put("my", "chat", "စကားပြောခန်း");
        put("my", "overlay_btn", "💬 အခြား app များအပေါ် စကားပြောဘောင် ပြရန် ခွင့်ပြုပါ");
        put("my", "overlay_on", "✅ စကားပြောဘောင် - ဖွင့်ထားပါတယ်");
        put("my", "overlay_off", "💬 စကားပြောဘောင် - ပိတ်ထားပါတယ်");

        // 소리 구분 보호 기능 (3.0)
        put("ko","guard_title","🎯 내 목소리만 듣기 · 소리 구분 보호");
        put("ko","own_voice_only","🎯 내 목소리만 듣기");
        put("ko","own_voice_only_desc","기본은 켜져 있어요. 영상·음악·주변 대화·시끄러운 곳에서도 내 목소리에만 집중하고 다른 소리는 무시해요. 목소리를 등록하면 음높이가 자동으로 적용돼 가까운 내 목소리를 우선해요. 근접 음량 급증이나 등록 음높이 같은 내 목소리 증거가 없으면 영상·주변 소리로 보고 실행하지 않아요.");
        put("ko","own_voice_status_enrolled","🎯 내 목소리만 듣기 켜짐 · 등록 음높이 약 %dHz 자동 적용 중");
        put("ko","own_voice_status_unenrolled","🎯 내 목소리만 듣기 켜짐 · 가까운 목소리 우선 (목소리를 등록하면 더 정확해요)");
        put("ko","guard_media","영상 소리가 나면 듣기 멈추기");
        put("ko","guard_media_desc","내 목소리만 듣기가 꺼져 있을 때만 적용돼요. 켜져 있으면 영상·음악 중에도 듣기를 멈추지 않고 내 목소리에 집중해요.");
        put("ko","guard_noise","작은 소리·잡음 무시하기");
        put("ko","guard_noise_desc","내 목소리 증거가 약한 영상·주변 소리는 실행하지 않아요.");
        put("ko","guard_confirm","실행 전에 확인하기");
        put("ko","guard_confirm_desc","기본은 꺼져 있어요. 켜면 들은 명령을 먼저 보여주고, \"예\"라고 대답해야 실행해요.");
        put("ko","guard_risky","위험한 동작 전에 확인하기");
        put("ko","guard_risky_desc","기본은 켜져 있어요. 결제·삭제·전송 같은 중요한 동작 전에 \"예/아니오\"로 허락을 받아요. 끄면 묻지 않고 실행해요.");
        put("ko","guard_voice","엄격한 목소리 확인 (선택)");
        put("ko","guard_voice_desc","내 목소리만 듣기가 켜져 있으면 등록 음높이는 이미 자동 적용돼요. 이 스위치는 내 목소리만 듣기를 껐을 때 쓰는 엄격한 확인이에요.");
        put("ko","voice_enroll","🎙 내 목소리 등록하기");
        put("ko","voice_enrolled","✅ 내 목소리 등록됨");
        put("ko","voice_not_enrolled","아직 내 목소리가 등록되지 않았어요");
        put("ko","voice_enroll_msg","폰을 입에서 한 뼘쯤 떨어뜨리고, 시작 버튼을 누른 뒤 5초 동안 \"아~\" 하고 길게 말하거나 평소 목소리로 계속 말해주세요. 예: \"안녕하세요, 저는 잘 지내요. 오늘 날씨가 좋네요.\"");
        put("ko","voice_enroll_start","🎙 시작하기");
        put("ko","voice_enroll_rec","🎙 듣고 있어요… %d초 남음. \"아~\" 하고 길게 말해주세요.");
        put("ko","voice_enroll_retry","🔁 다시 시도하기");
        put("ko","voice_enroll_done","✅ 내 목소리를 등록했어요.");
        put("ko","voice_enroll_fail","목소리를 잘 못 들었어요. 조용한 곳에서 다시 해주세요.");
        put("ko","voice_fail_quiet","🔇 소리가 너무 작게 들렸어요. 폰을 입 가까이 대고, 조금 더 크게 \"아~\" 하고 길게 말해주세요.");
        put("ko","voice_fail_nopitch","🎙 소리는 들렸는데 목소리를 또렷이 못 잡았어요. 조용한 곳에서 \"아~\" 하고 길게, 일정한 목소리로 말해주세요.");
        put("ko","voice_fail_mic","⚠️ 마이크를 열지 못했어요. 다른 앱이 마이크를 쓰고 있지 않은지 확인하고, 설정에서 KaiVoice 마이크 허용이 켜져 있는지 봐주세요.");
        put("ko","voice_fail_perm","⚠️ 마이크 허용이 필요해요. 허용 창이 뜨면 \"허용\"을 눌러주세요. 안 뜨면 설정 > 앱 > KaiVoice > 권한에서 마이크를 켜주세요.");
        put("ko","voice_test","🔍 내 목소리 확인 테스트");
        put("ko","voice_test_msg","시작 버튼을 누른 뒤 5초 동안 \"아~\" 하고 길게 말해주세요. 등록한 목소리와 같은지 알려드릴게요.");
        put("ko","voice_test_ok","✅ 같은 목소리로 확인됐어요. (등록 %dHz · 지금 %dHz)");
        put("ko","voice_test_diff","⚠️ 등록한 목소리와 다르게 들렸어요. (등록 %dHz · 지금 %dHz) 본인 목소리라면 다시 등록해 주세요.");
        put("ko","voice_pitch_info","✅ 내 목소리 등록됨 (음높이 약 %dHz)");
        put("ko","voice_delete","등록한 목소리 지우기");
        put("ko","media_paused","🔇 영상 소리가 나고 있어 듣기를 멈췄어요. 영상이 끝나면 다시 들을게요.");
        put("ko","media_resumed","🎧 영상 소리가 끝났어요. 다시 듣는 중이에요.");
        put("ko","heard_confirm","이렇게 이해했어요: \"%s\" 실행할까요? \"예\" 또는 \"아니오\"라고 말하세요.");
        put("ko","ignored_noise","작은 소리라 무시했어요.");
        put("ko","voice_gate","🎙 목소리 확인 중이에요. 아무 말이나 짧게 해주세요.");
        put("ko","voice_mismatch","등록된 목소리와 달라서 무시했어요.");
        put("ko","ambient_ignored","영상·주변 소리로 보여 실행하지 않았어요. 폰 가까이에서 다시 말씀해 주세요.");
        put("ko","heard_not_executed","들었지만 내 목소리라는 증거가 약해 실행하지 않았어요: %s\n폰 가까이에서 다시 말씀해 주세요.");
        put("ko","unclear_command","명확한 지시로 들리지 않아 실행하지 않았어요: %s");
        put("ko","voice_match","✅ 내 목소리 확인됐어요. 이제 명령을 말씀하세요.");
        put("ko","quiet_stopped","🎧 한동안 말씀이 없어서 대기 상태로 바꿨어요. 다시 지시하려면 팝업을 누르거나 앱에서 시작 버튼을 눌러주세요. 평소 목소리로 말씀하시면 돼요.");
        put("ko","mic_no_input","🎙 마이크 소리가 들어오지 않고 있어요. 다른 앱이 마이크를 쓰고 있지 않은지 확인하고, 설정 > 앱 > KaiVoice > 권한에서 마이크 허용이 켜져 있는지 봐주세요. 확인하는 동안에도 KaiVoice는 계속 듣고 있을게요.");
        put("ko","popup_stopped","⏹ 듣기를 멈췄어요. 다시 쓰려면 KaiVoice 앱을 여세요.");
        put("en","guard_title","🎯 Listen only to my voice · Sound guard");
        put("en","own_voice_only","🎯 Listen only to my voice");
        put("en","own_voice_only_desc","On by default. In videos, music, nearby conversation, and noisy places, KaiVoice focuses only on your voice and ignores other sounds. If you enroll your voice, its pitch is applied automatically to prefer your close voice. Without owner-voice evidence such as a close-volume surge or enrolled-pitch match, video or ambient sound is not executed.");
        put("en","own_voice_status_enrolled","🎯 My-voice-only is on · enrolled pitch about %dHz applied automatically");
        put("en","own_voice_status_unenrolled","🎯 My-voice-only is on · close voice preferred (enroll your voice for better focus)");
        put("ja","own_voice_only","🎯 自分の声だけを聞く");
        put("ja","own_voice_only_desc","初期設定はオンです。動画・音楽・周りの会話・うるさい場所でも自分の声だけに集中し、他の音は無視します。声を登録すると音の高さが自動で適用されます。");
        put("ja","own_voice_status_enrolled","🎯 自分の声だけを聞く：オン · 登録した音の高さ約%dHzを自動適用中");
        put("ja","own_voice_status_unenrolled","🎯 自分の声だけを聞く：オン · 近い声を優先（声を登録するとより正確になります）");
        put("my","own_voice_only","🎯 ကျွန်ုပ်အသံကိုသာ နားထောင်ရန်");
        put("my","own_voice_only_desc","မူလအတိုင်း ဖွင့်ထားပါတယ်။ ဗီဒီယို၊ ဂီတ၊ ပတ်ဝန်းကျင် စကားပြောသံနှင့် ဆူညံသောနေရာများတွင်လည်း ကျွန်ုပ်အသံကိုသာ အာရုံစိုက်ပြီး အခြားအသံများကို လျစ်လျူရှုပါမည်။ အသံမှတ်ပုံတင်ထားလျှင် အသံအမြင့်ကို အလိုအလျောက် အသုံးပြုပါမည်။");
        put("my","own_voice_status_enrolled","🎯 ကျွန်ုပ်အသံသာ နားထောင်ခြင်း ဖွင့်ထားသည် · မှတ်ပုံတင်အသံအမြင့် %dHz ခန့်ကို အလိုအလျောက် သုံးနေသည်");
        put("my","own_voice_status_unenrolled","🎯 ကျွန်ုပ်အသံသာ နားထောင်ခြင်း ဖွင့်ထားသည် · နီးသောအသံကို ဦးစားပေးသည် (အသံမှတ်ပုံတင်လျှင် ပိုတိကျမည်)");
        put("en","guard_media","Pause listening while media plays");
        put("en","guard_media_desc","Only applies when Listen only to my voice is off. When that is on, listening continues during video or music and focuses on your voice.");
        put("en","guard_noise","Ignore faint noise");
        put("en","guard_noise_desc","Video or ambient sound with weak owner-voice evidence is not executed.");
        put("ko","noisy_rescue","🎙 시끄러운 곳에서도 내 목소리 살리기");
        put("ko","noisy_rescue_desc","기본은 켜져 있어요. 주변이 시끄러워도 내 목소리 증거와 명확한 지시가 있을 때만 실행해요. 목소리를 등록하면 내 목소리만 듣기에서 등록 음높이가 자동 적용돼요. 폰을 입 가까이 대면 더 잘 돼요.");
        put("ko","noisy_rescue_status","🎙 주변이 시끄러워도 들은 후보를 확인하고 있어요. 폰을 입 가까이 대면 더 잘 돼요.");
        put("ko","noisy_gate_pass","🎙 시끄러워서 목소리 확인이 애매해요. 그래도 명령을 들어볼게요.");
        put("en","noisy_rescue","🎙 Keep my voice in noisy places");
        put("en","noisy_rescue_desc","On by default. Even when surroundings are loud, only a clear instruction with owner-voice evidence is executed. If you enroll your voice, Listen only to my voice applies its pitch automatically. Holding the phone closer to your mouth helps.");
        put("en","noisy_rescue_status","🎙 It is noisy, but I am checking what I heard. Holding the phone closer to your mouth helps.");
        put("en","noisy_gate_pass","🎙 Noise made voice check unclear. I will still listen for your command.");
        put("ja","noisy_rescue","🎙 うるさい場所でも自分の声を拾う");
        put("ja","noisy_rescue_desc","初期設定はオンです。周りがうるさくても命令候補を捨てず、AI補正で直して実行します。声を登録して声チェックをオンにすると、登録した音の高さに近い音を優先します。スマホを口に近づけるとより良くなります。");
        put("ja","noisy_rescue_status","🎙 周りがうるさくても、聞いた候補を確認しています。スマホを口に近づけるとより良くなります。");
        put("ja","noisy_gate_pass","🎙 うるさくて声チェックが曖昧です。それでも命令を聞きます。");
        put("my","noisy_rescue","🎙 ဆူညံသောနေရာတွင်လည်း ကျွန်ုပ်အသံကို ဖမ်းရန်");
        put("my","noisy_rescue_desc","မူလအတိုင်း ဖွင့်ထားပါတယ်။ ပတ်ဝန်းကျင် ဆူညံနေလည်း အမိန့်စကား ကိုယ်စားလှယ်များကို မပစ်ဘဲ AI ပြင်ဆင်မှုဖြင့် ပြင်ပြီး လုပ်ဆောင်ပါမည်။ အသံမှတ်ပုံတင်ပြီး အသံစစ်ဆေးမှုကို ဖွင့်ထားလျှင် မှတ်ပုံတင်ထားသော အသံအမြင့်နှင့် နီးသော အသံကို ဦးစားပေးပါမည်။ ဖုန်းကို ပါးစပ်နှင့် နီးနီးထားလျှင် ပိုကောင်းပါမည်။");
        put("my","noisy_rescue_status","🎙 ပတ်ဝန်းကျင် ဆူညံနေလည်း ကြားရသော စကားကို စစ်ဆေးနေပါတယ်။ ဖုန်းကို ပါးစပ်နှင့် နီးနီးထားလျှင် ပိုကောင်းပါမည်။");
        put("my","noisy_gate_pass","🎙 ဆူညံမှုကြောင့် အသံစစ်ဆေးမှု မရှင်းပါ။ အမိန့်စကားကို ဆက်နားထောင်ပါမည်။");
        put("en","guard_confirm","Confirm before running");
        put("en","guard_confirm_desc","Off by default. When on, it shows what was heard first and runs only if you say yes.");
        put("en","guard_risky","Confirm risky actions");
        put("en","guard_risky_desc","On by default. It asks yes/no before important actions like payment, deletion, or sending. Turn it off to run without asking.");
        put("en","guard_voice","Strict voice check (optional)");
        put("en","guard_voice_desc","When Listen only to my voice is on, your enrolled pitch is already applied automatically. This switch is the strict check used when that mode is off.");
        put("en","voice_enroll","🎙 Enroll my voice");
        put("en","voice_enrolled","✅ My voice is enrolled");
        put("en","voice_not_enrolled","My voice is not enrolled yet");
        put("en","voice_enroll_msg","Hold the phone a hand's width from your mouth, tap Start, then say \"ah~\" for 5 seconds or keep speaking normally. e.g. \"Hello, I am doing well. The weather is nice today.\"");
        put("en","voice_enroll_start","🎙 Start");
        put("en","voice_enroll_rec","🎙 Listening… %d seconds left. Please say \"ah~\" in a long voice.");
        put("en","voice_enroll_retry","🔁 Try again");
        put("en","voice_enroll_done","✅ Your voice is enrolled.");
        put("en","voice_enroll_fail","I could not hear your voice well. Please retry somewhere quiet.");
        put("en","voice_fail_quiet","🔇 Your voice was too quiet. Hold the phone closer to your mouth and say \"ah~\" a bit louder and longer.");
        put("en","voice_fail_nopitch","🎙 I heard sound but could not catch your voice clearly. Somewhere quiet, say \"ah~\" in a long, steady voice.");
        put("en","voice_fail_mic","⚠️ I could not open the microphone. Check no other app is using it, and that KaiVoice microphone permission is on in Settings.");
        put("en","voice_fail_perm","⚠️ Microphone permission is needed. Tap Allow if asked, or turn on Microphone in Settings > Apps > KaiVoice > Permissions.");
        put("en","voice_test","🔍 Test my voice");
        put("en","voice_test_msg","Tap Start, then say \"ah~\" for 5 seconds. I will tell you if it matches your enrolled voice.");
        put("en","voice_test_ok","✅ This matches your enrolled voice. (enrolled %dHz · now %dHz)");
        put("en","voice_test_diff","⚠️ This sounds different from your enrolled voice. (enrolled %dHz · now %dHz) If this is you, please enroll again.");
        put("en","voice_pitch_info","✅ My voice is enrolled (pitch about %dHz)");
        put("en","voice_delete","Delete enrolled voice");
        put("en","media_paused","🔇 Media is playing, so I paused listening. I will resume when it ends.");
        put("en","media_resumed","🎧 Media ended. Listening again.");
        put("en","heard_confirm","I understood: \"%s\" Shall I run it? Say yes or no.");
        put("en","ignored_noise","Ignored a faint sound.");
        put("en","voice_gate","🎙 Checking your voice. Please say something short.");
        put("en","voice_mismatch","That voice differs from the enrolled voice, so I ignored it.");
        put("en","ambient_ignored","That sounded like video or ambient sound, so I did not run it. Please speak closer to the phone.");
        put("en","heard_not_executed","I heard this, but owner-voice evidence was weak, so I did not run it: %s\nPlease speak closer to the phone.");
        put("en","unclear_command","That did not sound like a clear instruction, so I did not run it: %s");
        put("ja","ambient_ignored","動画や周りの音のように聞こえたため実行しませんでした。スマホに近づいてもう一度話してください。");
        put("ja","heard_not_executed","聞きましたが、自分の声という証拠が弱いため実行しませんでした：%s\nスマホに近づいてもう一度話してください。");
        put("ja","unclear_command","明確な指示に聞こえなかったため実行しませんでした：%s");
        put("my","ambient_ignored","ဗီဒီယို သို့မဟုတ် ပတ်ဝန်းကျင်အသံလို့ ထင်ရလို့ မလုပ်ဆောင်ပါ။ ဖုန်းနှင့် နီးနီးကပ်ပြီး ပြန်ပြောပါ။");
        put("my","heard_not_executed","ကြားရပေမယ့် ကိုယ့်အသံဖြစ်ကြောင်း အထောက်အထား အားနည်းလို့ မလုပ်ဆောင်ပါ - %s\nဖုန်းနှင့် နီးနီးကပ်ပြီး ပြန်ပြောပါ။");
        put("my","unclear_command","ရှင်းလင်းသော ညွှန်ကြားချက်လို့ မကြားရလို့ မလုပ်ဆောင်ပါ - %s");
        put("en","voice_match","✅ Voice confirmed. Now please give your command.");
        put("en","quiet_stopped","🎧 I have not heard anything for a while, so I switched to standby. Tap the popup or the start button in the app to give a command again. Your normal voice is fine.");
        put("en","mic_no_input","🎙 No microphone sound is coming in. Check that no other app is using the microphone, and that Microphone permission is on in Settings > Apps > KaiVoice > Permissions. KaiVoice will keep listening while you check.");
        put("ja","mic_no_input","🎙 マイクの音が入っていません。他のアプリがマイクを使っていないか、設定 > アプリ > KaiVoice > 権限でマイクが許可されているか確認してください。確認中もKaiVoiceは聞き続けます。");
        put("my","mic_no_input","🎙 မိုက်ခရိုဖုန်းအသံ မဝင်လာပါ။ အခြား app က မိုက်ခရိုဖုန်းကို သုံးနေသလား စစ်ဆေးပြီး Settings > Apps > KaiVoice > Permissions တွင် Microphone ခွင့်ပြုချက် ဖွင့်ထားသလား ကြည့်ပါ။ စစ်ဆေးနေစဉ် KaiVoice က ဆက်နားထောင်နေပါမည်။");
        put("en","popup_stopped","⏹ Stopped listening. Open the KaiVoice app to use it again.");

        // 음성 인식 정확도 (4.8) + 모든 언어 인식률 (4.9)
        put("ko","asr_title","🎯 음성 인식 (6.0: 직접 녹음 + Gemini 전사)");
        put("ko","asr_desc","6.0부터 폰 음성 인식기 대신 마이크로 직접 녹음해 Gemini가 알아들어요. 평소 목소리로 말씀하시면 되고, 말이 끝나면 잠시 뒤 실행해요. API 키가 필요해요.");
        put("ko","asr_lang_detect","🌐 언어 자동 감지");
        put("ko","asr_lang_detect_desc","언어를 직접 고르면(예: 한국어) 그 언어로 고정해서 들어요. 자동 감지는 언어를 \"자동(폰 언어)\"으로 둔 경우에만 동작해요. 한국어로 골랐는데 영어로 잘못 듣는 일이 없게 했어요.");
        put("ko","detected_lang","감지된 언어: %s");
        put("ko","detected_lang_none","감지된 언어: 아직 없음 (말씀하시면 여기에 나와요)");
        put("ko","lang_detect_unsupported","이 폰은 언어 자동 감지를 지원하지 않아요(안드로이드 14 이상 필요). 고른 언어로 듣고, AI 교정이 다른 언어도 도와줘요.");
        put("ko","asr_correct","AI로 인식 후보 교정하기");
        put("ko","asr_correct_desc","기본은 켜져 있어요. 인식 후보 여러 개를 AI가 문맥으로 보고 가장 그럴듯한 명령으로 바로잡아요. 앱 이름을 잘못 들었을 때 도움이 돼요. 끄면 가장 좋은 후보를 바로 실행해요.");
        put("ko","asr_correcting","✏️ 들은 말을 확인하고 있어요…");
        put("ko","asr_corrected","✏️ 이렇게 이해했어요: %s");
        put("ko","asr_candidates","인식 후보: %s");
        put("ko","mic_hint","🎙 마이크 음량: 폰을 입 가까이 대고 말씀하세요.");
        put("ko","mic_level","🎙 마이크 음량 %s");
        put("ko","mic_low","🎙 목소리가 작게 들려요. 폰을 입 가까이 대고 조금 더 크게 말씀하세요.");
        put("ko","partial_heard","👂 듣는 중: %s");
        put("ko","lang_chosen_ok","✅ 선택하신 언어(%s)로 듣고 있어요. 폰 언어와 달라도 괜찮아요.");
        put("ko","recog_lang_info","지금 음성 인식 언어: %s · 폰 언어: %s");
        put("en","asr_title","🎯 Speech recognition (6.0: direct recording + Gemini)");
        put("en","asr_desc","From 6.0, KaiVoice records directly with the microphone and Gemini transcribes it, instead of the phone speech recognizer. Speak in your normal voice; it runs shortly after you finish. An API key is required.");
        put("en","asr_lang_detect","🌐 Auto-detect language");
        put("en","asr_lang_detect_desc","If you pick a language yourself (for example Korean), listening is fixed to that language. Auto-detection only works when the language is set to Auto (phone language), so Korean speech is not misheard as English.");
        put("en","detected_lang","Detected language: %s");
        put("en","detected_lang_none","Detected language: none yet (speak and it will show here)");
        put("en","lang_detect_unsupported","This phone does not support language auto-detection (needs Android 14+). It listens in the chosen language, and AI correction still helps with other languages.");
        put("ja","asr_title","🎯 音声認識 (6.0)");
        put("ja","asr_lang_detect","🌐 言語の自動検出");
        put("ja","asr_lang_detect_desc","初期設定はオンです。対応スマホ（Android 14以上）では、話す言語を自動で見分けてその言語で聞きます。オフにすると上で選んだ言語だけで聞きます。");
        put("ja","detected_lang","検出された言語：%s");
        put("ja","detected_lang_none","検出された言語：まだありません（話すとここに出ます）");
        put("my","asr_title","🎯 အသံမှတ်သားမှု (6.0)");
        put("my","asr_lang_detect","🌐 ဘာသာစကား အလိုအလျောက် သိရှိရန်");
        put("my","asr_lang_detect_desc","မူလအတိုင်း ဖွင့်ထားပါတယ်။ ပံ့ပိုးသော ဖုန်း (Android 14 နှင့်အထက်) တွင် ပြောသော ဘာသာစကားကို အလိုအလျောက် သိရှိ၍ ထိုဘာသာဖြင့် နားထောင်ပါမယ်။ ပိတ်ထားလျှင် အထက်တွင် ရွေးထားသော ဘာသာဖြင့်သာ နားထောင်ပါမယ်။");
        put("my","detected_lang","သိရှိသော ဘာသာစကား - %s");
        put("my","detected_lang_none","သိရှိသော ဘာသာစကား - မရှိသေးပါ (ပြောလိုက်လျှင် ဒီမှာ ပြပါမယ်)");
        put("en","asr_correct","Correct candidates with AI");
        put("en","asr_correct_desc","On by default. AI looks at several recognition candidates in context and fixes the most likely command, which helps when an app name is misheard. Turn it off to run the best candidate right away.");
        put("en","asr_correcting","✏️ Checking what I heard…");
        put("en","asr_corrected","✏️ I understood: %s");
        put("en","asr_candidates","Recognition candidates: %s");
        put("en","mic_hint","🎙 Microphone level: hold the phone close to your mouth.");
        put("en","mic_level","🎙 Microphone level %s");
        put("en","mic_low","🎙 Your voice sounds quiet. Hold the phone closer to your mouth and speak a little louder.");
        put("en","partial_heard","👂 Hearing: %s");
        put("en","lang_chosen_ok","✅ Listening in your chosen language (%s). It is fine if it differs from your phone language.");
        put("ja","lang_chosen_ok","✅ 選んだ言語（%s）で聞いています。スマホの言語と違っても大丈夫です。");
        put("my","lang_chosen_ok","✅ ရွေးထားသော ဘာသာစကား (%s) ဖြင့် နားထောင်နေပါတယ်။ ဖုန်းဘာသာစကားနှင့် မတူလည်း အဆင်ပြေပါတယ်။");
        put("en","recog_lang_info","Speech recognition language: %s · Phone language: %s");

        // API 키 저장 확인 (5.2): 저장됐는지 분명히 보여준다
        put("ko","key_saved_ok","✅ API 키가 저장됐어요");
        put("ko","key_status_saved","✅ 저장된 키: %s\n🕐 저장 시간: %s");
        put("ko","key_status_saved_notime","✅ 저장된 키: %s\n🕐 저장 시간: 기록 없음 (예전에 저장한 키예요)");
        put("ko","key_not_saved","⚠️ 아직 키가 저장 안 됐어요.\n키를 넣고 \"키 저장하기\"를 눌러주세요.");
        put("ko","key_empty_warn","⚠️ 키가 비어 있어요. 키를 먼저 넣어주세요. 저장하지 않았어요.");
        put("ko","key_unsaved_change","✏️ 입력칸 내용이 저장된 키와 달라요. 아직 저장 안 됐어요. 바꾸려면 \"키 저장하기\"를 눌러주세요.");
        put("ko","key_save_fail","❌ 키를 저장하지 못했어요. 다시 눌러주세요.");
        put("ko","key_test_btn","🔍 키가 정상 작동하는지 테스트하기");
        put("ko","key_testing","🔍 키를 테스트하고 있어요… 잠시만 기다려주세요.");
        put("ko","key_test_ok","✅ 키가 정상 작동해요");
        put("ko","key_test_fail","❌ 키 테스트 실패: %s");
        put("ko","key_test_netfail","인터넷 연결을 확인해 주세요. 와이파이나 데이터가 켜져 있는지 봐주세요.");
        put("ko","key_delete_btn","🗑 저장된 키 지우기");
        put("ko","key_delete_title","저장된 키를 지울까요?");
        put("ko","key_delete_msg","저장된 키 %s 를 지워요. 지우면 키를 다시 넣어야 음성 명령이 작동해요.");
        put("ko","key_deleted","🗑 저장된 키를 지웠어요. 이제 저장된 키가 없어요.");
        put("en","key_saved_ok","✅ API key saved");
        put("en","key_status_saved","✅ Saved key: %s\n🕐 Saved at: %s");
        put("en","key_status_saved_notime","✅ Saved key: %s\n🕐 Saved at: no record (saved earlier)");
        put("en","key_not_saved","⚠️ No key saved yet.\nEnter your key and tap \"Save key\".");
        put("en","key_empty_warn","⚠️ The key box is empty. Enter a key first. Nothing was saved.");
        put("en","key_unsaved_change","✏️ The text in the box differs from the saved key. It is not saved yet. Tap \"Save key\" to change it.");
        put("en","key_save_fail","❌ Could not save the key. Please tap again.");
        put("en","key_test_btn","🔍 Test if the key works");
        put("en","key_testing","🔍 Testing the key… please wait a moment.");
        put("en","key_test_ok","✅ The key works");
        put("en","key_test_fail","❌ Key test failed: %s");
        put("en","key_test_netfail","Check your internet connection. Make sure Wi-Fi or mobile data is on.");
        put("en","key_delete_btn","🗑 Delete saved key");
        put("en","key_delete_title","Delete the saved key?");
        put("en","key_delete_msg","This deletes the saved key %s. You will need to enter a key again for voice commands to work.");
        put("en","key_deleted","🗑 Saved key deleted. There is no saved key now.");
        put("ja","key_saved_ok","✅ APIキーを保存しました");
        put("ja","key_status_saved","✅ 保存済みキー：%s\n🕐 保存時刻：%s");
        put("ja","key_status_saved_notime","✅ 保存済みキー：%s\n🕐 保存時刻：記録なし（以前保存したキーです）");
        put("ja","key_not_saved","⚠️ まだキーが保存されていません。\nキーを入れて「キーを保存」を押してください。");
        put("ja","key_empty_warn","⚠️ キーが空です。先にキーを入れてください。保存していません。");
        put("ja","key_unsaved_change","✏️ 入力欄の内容が保存済みキーと違います。まだ保存されていません。変えるには「キーを保存」を押してください。");
        put("ja","key_save_fail","❌ キーを保存できませんでした。もう一度押してください。");
        put("ja","key_test_btn","🔍 キーが正常に動くかテストする");
        put("ja","key_testing","🔍 キーをテストしています…少しお待ちください。");
        put("ja","key_test_ok","✅ キーは正常に動いています");
        put("ja","key_test_fail","❌ キーテスト失敗：%s");
        put("ja","key_test_netfail","インターネット接続を確認してください。Wi-Fiやデータがオンか見てください。");
        put("ja","key_delete_btn","🗑 保存済みキーを消す");
        put("ja","key_delete_title","保存済みキーを消しますか？");
        put("ja","key_delete_msg","保存済みキー %s を消します。消すと、音声コマンドを使うにはキーを入れ直す必要があります。");
        put("ja","key_deleted","🗑 保存済みキーを消しました。今は保存済みキーがありません。");
        put("my","key_saved_ok","✅ API key သိမ်းပြီးပါပြီ");
        put("my","key_status_saved","✅ သိမ်းထားသော key - %s\n🕐 သိမ်းချိန် - %s");
        put("my","key_status_saved_notime","✅ သိမ်းထားသော key - %s\n🕐 သိမ်းချိန် - မှတ်တမ်းမရှိပါ (အရင်က သိမ်းထားသော key ဖြစ်ပါတယ်)");
        put("my","key_not_saved","⚠️ Key မသိမ်းရသေးပါ။\nKey ထည့်ပြီး \"Key သိမ်းရန်\" ကို နှိပ်ပါ။");
        put("my","key_empty_warn","⚠️ Key အကွက် လွတ်နေပါတယ်။ Key အရင်ထည့်ပါ။ မသိမ်းရသေးပါ။");
        put("my","key_unsaved_change","✏️ အကွက်ထဲက စာသားသည် သိမ်းထားသော key နှင့် မတူပါ။ မသိမ်းရသေးပါ။ ပြောင်းရန် \"Key သိမ်းရန်\" ကို နှိပ်ပါ။");
        put("my","key_save_fail","❌ Key မသိမ်းနိုင်ပါ။ ထပ်နှိပ်ပါ။");
        put("my","key_test_btn","🔍 Key အလုပ်လုပ်မလုပ် စမ်းသပ်ရန်");
        put("my","key_testing","🔍 Key ကို စမ်းသပ်နေပါတယ်… ခဏစောင့်ပါ။");
        put("my","key_test_ok","✅ Key အလုပ်လုပ်ပါတယ်");
        put("my","key_test_fail","❌ Key စမ်းသပ်မှု မအောင်မြင်ပါ - %s");
        put("my","key_test_netfail","အင်တာနက် ချိတ်ဆက်မှု စစ်ပါ။ Wi-Fi သို့မဟုတ် ဒေတာ ဖွင့်ထားမထား ကြည့်ပါ။");
        put("my","key_delete_btn","🗑 သိမ်းထားသော key ဖျက်ရန်");
        put("my","key_delete_title","သိမ်းထားသော key ကို ဖျက်မလား?");
        put("my","key_delete_msg","သိမ်းထားသော key %s ကို ဖျက်ပါမယ်။ ဖျက်လျှင် အသံအမိန့် အလုပ်လုပ်ရန် key ပြန်ထည့်ရပါမယ်။");
        put("my","key_deleted","🗑 သိမ်းထားသော key ဖျက်ပြီးပါပြီ။ ယခု သိမ်းထားသော key မရှိပါ။");
        // 팝업 탭 토글 + 명령이 실행으로 넘어가지 않을 때 이유 (5.3)
        put("ko","popup_on","🟢 듣기 시작했어요. 말씀하세요. 팝업을 다시 누르면 꺼져요.");
        put("ko","popup_off","🔴 듣기를 멈췄어요. 아이콘이 사라져요. 다시 시작하려면 KaiVoice 앱을 열어주세요.");
        put("ko","lang_fixed","선택한 언어로 고정해서 들어요: %s");
        put("ko","duplicate_cmd","같은 명령을 방금 처리했어요. 잠시 뒤 다시 말씀해 주세요.");
        put("ko","already_running","아직 실행 중이에요. 끝나면 다시 말씀해 주세요.");
        put("ko","relisten_blocked_bg","⚠️ 다른 앱에서는 팝업(작은 아이콘)이 켜져 있어야 계속 들을 수 있어요. KaiVoice 앱에서 팝업을 켜거나, 앱으로 돌아와 시작 버튼을 눌러주세요.");
        put("ko","relisten_waiting","⚠️ 앞 명령이 오래 걸려서 듣기를 기다리고 있어요. 끝나면 바로 다시 들을게요.");
        put("ko","relisten_reset","⚠️ 듣기가 오래 멈춰 있어 다시 시작했어요. 말씀해 주세요.");
        put("ko","media_only","🔇 지금은 영상·음악이 재생 중이라 미디어 명령(멈춰, 다음 곡 등)만 받아요. 다른 명령은 영상을 멈춘 뒤 말씀해 주세요.");
        put("ko","recog_error","⚠️ 음성 인식에 문제가 생겼어요. 다시 말씀해 주세요.");
        put("ko","recog_busy","⚠️ 음성 인식기가 바빠서 다시 준비하고 있어요. 잠시 뒤 말씀해 주세요.");
        put("en","popup_on","🟢 Listening started. Please speak. Tap the popup again to turn it off.");
        put("en","popup_off","🔴 Listening stopped. The icon will disappear. Open KaiVoice to start again.");
        put("en","lang_fixed","Listening is fixed to your chosen language: %s");
        put("en","duplicate_cmd","I just handled that same command. Please say it again in a moment.");
        put("en","already_running","Still working on the last command. Please speak again when it finishes.");
        put("en","relisten_blocked_bg","⚠️ To keep listening in other apps, the popup icon must be on. Turn it on in KaiVoice, or come back to the app and press start.");
        put("en","relisten_waiting","⚠️ The previous command is taking long, so listening is waiting. It will resume as soon as it finishes.");
        put("en","relisten_reset","⚠️ Listening was stuck for a long time, so I restarted it. Please speak.");
        put("en","media_only","🔇 Media is playing, so I only take media commands (pause, next track). For other commands, pause the video first.");
        put("en","recog_error","⚠️ Speech recognition hit a problem. Please say it again.");
        put("en","recog_busy","⚠️ The recognizer was busy, so I am resetting it. Please speak again in a moment.");
        put("ja","popup_on","🟢 聞き始めました。話してください。もう一度押すと止まります。");
        put("ja","popup_off","🔴 聞くのを止めました。アイコンは消えます。再開するにはKaiVoiceアプリを開いてください。");
        put("ja","lang_fixed","選んだ言語で固定して聞いています：%s");
        put("my","popup_on","🟢 နားထောင်ခြင်း စတင်ပါပြီ။ ပြောပါ။ ထပ်နှိပ်လျှင် ရပ်ပါမယ်။");
        put("my","popup_off","🔴 နားထောင်ခြင်း ရပ်လိုက်ပါပြီ။ အိုင်ကွန် ပျောက်ပါမယ်။ ပြန်စရန် KaiVoice app ကို ဖွင့်ပါ။");
        put("my","lang_fixed","ရွေးထားသော ဘာသာဖြင့်သာ နားထောင်နေပါတယ် - %s");
        // 진단 기록 + 배터리 최적화 (5.4)
        put("ko","diag_title","🩺 진단 기록");
        put("ko","diag_desc","작동이 안 될 때 어디서 막혔는지 시간순으로 기록해요. 아래 버튼으로 복사해서 Kai에게 보내주시면 기록을 보고 고칠 수 있어요. API 키 전체는 기록되지 않아요.");
        put("ko","diag_copy","📋 진단 기록 복사하기");
        put("ko","diag_share","📤 진단 기록 공유하기");
        put("ko","diag_clear","🗑 진단 기록 지우기");
        put("ko","diag_copied","진단 기록을 복사했어요. 채팅에 붙여넣어 주세요.");
        put("ko","diag_cleared","진단 기록을 지웠어요.");
        put("ko","diag_empty","아직 기록이 없어요. 듣기를 시작하면 기록이 쌓여요.");
        put("ko","battery_on","✅ 배터리 최적화 제외: 켜져 있어요 (절전으로 죽지 않아요)");
        put("ko","battery_off","⚠️ 배터리 최적화 제외: 꺼져 있어요 (삼성 절전이 앱을 죽일 수 있어요)");
        put("ko","battery_btn","🔋 배터리 최적화 제외하기");
        put("ko","battery_desc","삼성폰은 절전 정책으로 배경 앱을 죽여서, 다른 앱에서 듣기가 끊길 수 있어요. 위 버튼에서 허용해 주세요. 그래도 끊기면 설정 > 배터리 > 백그라운드 사용 제한에서 KaiVoice를 '제한 없음'으로 해주세요.");
        put("ko","a11y_not_bound","⚠️ 접근성은 켜져 있는데 서비스가 아직 안 붙었어요. 접근성 설정에서 KaiVoice를 껐다가 다시 켜주세요.");
        put("ko","empty_transcript","🗣 목소리는 들렸는데 말을 못 알아들었어요. 같은 녹음으로 다시 들어봐도 비어 있었어요. 조금 더 가까이에서 한 번 더 말씀해 주세요.");
        put("ko","battery_bubble","🔋 배터리 최적화 제외가 꺼져 있어요. 삼성 절전이 KaiVoice를 죽이면 다른 앱에서 듣기가 끊길 수 있어요. KaiVoice 앱 아래쪽 진단 카드에서 '배터리 최적화 제외하기'를 눌러 허용해 주세요.");
        put("ko","center_video_opened","▶ 화면 가운데 영상을 눌러 열었어요.");
        put("ko","center_video_played","▶ 화면 가운데 영상을 눌러 재생했어요.");
        put("ko","center_video_fail_open","❌ 유튜브 화면이 뜨지 않아서 가운데 영상을 재생하지 못했어요. 유튜브를 열어 둔 채 다시 말씀해 주세요.");
        put("ko","center_video_fail_tap","❌ 화면 가운데 영상을 누르지 못했어요. 접근성이 켜져 있는지 확인하고 다시 말씀해 주세요.");
        put("ko","skip_done","⏭ 스킵 버튼을 눌렀어요.");
        put("ko","skip_not_found","❌ 스킵 버튼을 찾지 못했어요. 광고가 끝나면 다시 말씀해 주세요.");
        put("ko","center_video_fail_play","❌ 가운데 영상을 눌렀지만 재생이 시작되지 않았어요. 영상을 손으로 한 번 누르거나 다시 말씀해 주세요.");
        put("ko","center_video_left","❌ 광고나 외부 링크로 넘어간 것 같아 바로 뒤로 돌아왔어요. 더 누르지 않았어요. 영상을 손으로 한 번 누르거나 다시 말씀해 주세요.");
        put("ko","center_video_no_safe","❌ 광고가 아닌 가운데 영상을 찾지 못해 누르지 않았어요. 화면을 조금 내리거나 다시 말씀해 주세요.");
        put("en","diag_title","🩺 Diagnostics");
        put("en","diag_desc","Records where things get stuck, in time order. Copy it and send it to Kai to get fixes based on the log. Your full API key is never recorded.");
        put("en","diag_copy","📋 Copy diagnostic log");
        put("en","diag_share","📤 Share diagnostic log");
        put("en","diag_clear","🗑 Clear diagnostic log");
        put("en","diag_copied","Diagnostic log copied. Paste it in chat.");
        put("en","diag_cleared","Diagnostic log cleared.");
        put("en","diag_empty","No log yet. It fills up once listening starts.");
        put("en","battery_on","✅ Battery optimization exemption: ON");
        put("en","battery_off","⚠️ Battery optimization exemption: OFF (battery saver may kill the app)");
        put("en","battery_btn","🔋 Exempt from battery optimization");
        put("en","battery_desc","Samsung battery saver can kill background listening. Allow the exemption above; if it still stops, set KaiVoice to 'Unrestricted' in Settings > Battery > Background usage limits.");
        put("en","a11y_not_bound","⚠️ Accessibility is on but the service is not bound yet. Turn KaiVoice off and on again in accessibility settings.");
        put("en","empty_transcript","🗣 I heard your voice but could not make out the words, even after re-listening to the same recording. Please say it once more, a little closer.");
        put("en","battery_bubble","🔋 Battery optimization exemption is off. Battery saver may kill KaiVoice and cut off listening in other apps. Please allow it from the diagnostics card in KaiVoice.");
        put("en","center_video_opened","▶ Tapped the video in the center of the screen to open it.");
        put("en","center_video_played","▶ Tapped the video in the center of the screen and played it.");
        put("en","center_video_fail_open","❌ YouTube did not come to the front, so I could not play the center video. Please open YouTube and say it again.");
        put("en","center_video_fail_tap","❌ I could not tap the video in the center of the screen. Please check accessibility and say it again.");
        put("en","skip_done","⏭ Tapped the skip button.");
        put("en","skip_not_found","❌ I could not find a skip button. Please say it again when the ad ends.");
        put("en","center_video_fail_play","❌ I tapped the center video but playback did not start. Please tap it once or say it again.");
        put("en","center_video_left","❌ That tap seems to have opened an ad or external link, so I went straight back and tapped nothing else. Please tap the video once or say it again.");
        put("en","center_video_no_safe","❌ I could not find a non-ad video in the center, so I tapped nothing. Please scroll a little or say it again.");
        put("ja","empty_transcript","🗣 声は聞こえましたが言葉が聞き取れませんでした。同じ録音をもう一度聞いても空でした。もう少し近づいて言ってください。");
        put("ja","battery_bubble","🔋 バッテリー最適化の除外がオフです。節電でKaiVoiceが止まると他のアプリで聞き取りが切れることがあります。KaiVoiceの診断カードから許可してください。");
        put("ja","center_video_opened","▶ 画面中央の動画をタップして開きました。");
        put("ja","center_video_played","▶ 画面中央の動画をタップして再生しました。");
        put("ja","center_video_fail_open","❌ YouTube画面が表示されず、中央の動画を再生できませんでした。YouTubeを開いてもう一度言ってください。");
        put("ja","center_video_fail_tap","❌ 画面中央の動画をタップできませんでした。ユーザー補助を確認してもう一度言ってください。");
        put("ja","skip_done","⏭ スキップボタンを押しました。");
        put("ja","skip_not_found","❌ スキップボタンが見つかりませんでした。広告が終わったらもう一度言ってください。");
        put("ja","center_video_fail_play","❌ 中央の動画をタップしましたが再生が始まりませんでした。もう一度言ってください。");
        put("ja","center_video_left","❌ 広告や外部リンクに移動したようなので、すぐ戻ってそれ以上タップしませんでした。もう一度言ってください。");
        put("ja","center_video_no_safe","❌ 広告ではない中央の動画が見つからず、タップしませんでした。少しスクロールしてもう一度言ってください。");
        put("my","empty_transcript","🗣 အသံကြားရပေမယ့် စကားကို နားမလည်နိုင်ပါ။ တူညီသောအသံဖမ်းကို ထပ်နားထောင်သော်လည်း ဗလာဖြစ်နေသည်။ နည်းနည်းနီးနီး ထပ်ပြောပါ။");
        put("my","battery_bubble","🔋 Battery optimization exemption ပိတ်ထားသည်။ ဘက်ထရီချွေတာမှုက KaiVoice ကို ရပ်လိုက်လျှင် အခြား app များတွင် နားထောင်ခြင်း ပြတ်နိုင်သည်။ KaiVoice diagnostics card မှ ခွင့်ပြုပါ။");
        put("my","center_video_opened","▶ မျက်နှာပြင်အလယ်ရှိ ဗီဒီယိုကို နှိပ်၍ ဖွင့်ပြီးပါပြီ။");
        put("my","center_video_played","▶ မျက်နှာပြင်အလယ်ရှိ ဗီဒီယိုကို နှိပ်၍ ဖွင့်ပြီးပါပြီ။");

        // 6.0: 직접 녹음 + Gemini 오디오 전사
        put("ko","gemini_audio","🎙 직접 녹음해서 Gemini로 알아듣기 (권장)");
        put("ko","gemini_audio_desc","기본은 켜져 있어요. 마이크로 직접 녹음해 Gemini가 명령을 알아들어요. 폰 음성 인식기가 목소리를 못 알아듣는 문제를 피할 수 있고, 듣기 시작/종료 삐 소리도 없어요. API 키가 필요하고, 말이 끝나면 전사하는 동안 잠깐 기다려요. 끄면 예전 폰 음성 인식 방식으로 들어요.");
        put("ko","transcribing","💙 들었어요. 알아듣는 중이에요…");
        put("en","gemini_audio","🎙 Record directly and transcribe with Gemini (recommended)");
        put("en","gemini_audio_desc","On by default. KaiVoice records with the microphone and Gemini transcribes your command, avoiding phone recognizer failures and beep sounds. An API key is required, and there is a short wait while it transcribes after you finish speaking. Turn off to use the old phone speech recognizer.");
        put("en","transcribing","💙 Heard you. Transcribing…");
        put("ja","gemini_audio","🎙 直接録音してGeminiで聞き取る（推奨）");
        put("ja","gemini_audio_desc","初期設定はオンです。マイクで直接録音し、Geminiが命令を聞き取ります。スマホの音声認識が声を聞き取れない問題を避けられ、開始・終了のビープ音もありません。APIキーが必要で、話し終わった後に少し待ちます。オフにすると従来のスマホ音声認識に戻ります。");
        put("ja","transcribing","💙 聞きました。聞き取り中です…");
        put("my","gemini_audio","🎙 တိုက်ရိုက် အသံဖမ်းပြီး Gemini ဖြင့် နားလည်ရန် (အကြံပြုသည်)");
        put("my","gemini_audio_desc","မူလအတိုင်း ဖွင့်ထားပါတယ်။ မိုက်ခရိုဖုန်းဖြင့် တိုက်ရိုက် အသံဖမ်းပြီး Gemini က အမိန့်ကို နားလည်ပါမည်။ ဖုန်း အသံမှတ်သားစနစ် မကြားနိုင်သော ပြဿနာကို ရှောင်နိုင်ပြီး စတင်/ရပ် အသံလည်း မရှိပါ။ API key လိုအပ်ပြီး ပြောပြီးနောက် ခဏ စောင့်ရပါမည်။ ပိတ်လျှင် ယခင် ဖုန်း အသံမှတ်သားနည်းသို့ ပြန်သွားပါမည်။");
        put("my","transcribing","💙 ကြားလိုက်ပါပြီ။ နားလည်နေပါတယ်…");

        // 6.1: 스크롤 한 번만
        put("ko","scroll_down_done","한 번 내렸어요. 더 내리려면 다시 말씀해 주세요.");
        put("ko","scroll_up_done","한 번 올렸어요. 더 올리려면 다시 말씀해 주세요.");
        put("en","scroll_down_done","Scrolled down once. Say it again to scroll more.");
        put("en","scroll_up_done","Scrolled up once. Say it again to scroll more.");
        put("ja","scroll_down_done","一度だけ下にスクロールしました。もっと下げるにはもう一度言ってください。");
        put("ja","scroll_up_done","一度だけ上にスクロールしました。もっと上げるにはもう一度言ってください。");
        put("my","scroll_down_done","တစ်ကြိမ် အောက်သို့ ဆွဲချပြီးပါပြီ။ ထပ်ဆွဲချရန် ပြန်ပြောပါ။");
        put("my","scroll_up_done","တစ်ကြိမ် အပေါ်သို့ ဆွဲတင်ပြီးပါပြီ။ ထပ်ဆွဲတင်ရန် ပြန်ပြောပါ။");

        // 8.1: 횟수만큼 스크롤 완료 (실제 실행 횟수 표시)
        put("ko","scroll_down_done_n","%d번 내렸어요.");
        put("ko","scroll_up_done_n","%d번 올렸어요.");
        put("en","scroll_down_done_n","Scrolled down %d times.");
        put("en","scroll_up_done_n","Scrolled up %d times.");
        put("ja","scroll_down_done_n","%d回下にスクロールしました。");
        put("ja","scroll_up_done_n","%d回上にスクロールしました。");
        put("my","scroll_down_done_n","%d ကြိမ် အောက်သို့ ဆွဲချပြီးပါပြီ။");
        put("my","scroll_up_done_n","%d ကြိမ် အပေါ်သို့ ဆွဲတင်ပြီးပါပြီ။");

        // 9.0: 조금만/살짝 스크롤 완료 (실제 이동량을 그대로 표시)
        put("ko","scroll_down_small_done","조금만 내렸어요. 더 내리려면 다시 말씀해 주세요.");
        put("ko","scroll_up_small_done","조금만 올렸어요. 더 올리려면 다시 말씀해 주세요.");
        put("en","scroll_down_small_done","Scrolled down a little. Say it again to scroll more.");
        put("en","scroll_up_small_done","Scrolled up a little. Say it again to scroll more.");
        put("ja","scroll_down_small_done","少しだけ下にスクロールしました。もっと下げるにはもう一度言ってください。");
        put("ja","scroll_up_small_done","少しだけ上にスクロールしました。もっと上げるにはもう一度言ってください。");
        put("my","scroll_down_small_done","အနည်းငယ် အောက်သို့ ဆွဲချပြီးပါပြီ။ ထပ်ဆွဲချရန် ပြန်ပြောပါ။");
        put("my","scroll_up_small_done","အနည်းငယ် အပေါ်သို့ ဆွဲတင်ပြီးပါပြီ။ ထပ်ဆွဲတင်ရန် ပြန်ပြောပါ။");
        put("ko","scroll_down_small_done_n","조금씩 %d번 내렸어요.");
        put("ko","scroll_up_small_done_n","조금씩 %d번 올렸어요.");
        put("en","scroll_down_small_done_n","Scrolled down a little %d times.");
        put("en","scroll_up_small_done_n","Scrolled up a little %d times.");
        put("ja","scroll_down_small_done_n","少しずつ%d回下にスクロールしました。");
        put("ja","scroll_up_small_done_n","少しずつ%d回上にスクロールしました。");
        put("my","scroll_down_small_done_n","အနည်းငယ်စီ %d ကြိမ် အောက်သို့ ဆွဲချပြီးပါပြီ။");
        put("my","scroll_up_small_done_n","အနည်းငယ်စီ %d ကြိမ် အပေါ်သို့ ဆွဲတင်ပြီးပါပြီ။");

        // 8.3: 무료 한도 쿨다운 (남은 시간 + 로컬 명령만 가능)
        put("ko","quota_cooldown","⏳ 무료 사용 한도를 잠시 넘었어요. 약 %s 뒤 다시 돼요. 그 동안은 일시정지·스크롤·홈·닫기만 돼요.");
        put("ko","quota_sec","%d초");
        put("ko","quota_min","%d분");
        put("ko","quota_min_sec","%d분 %d초");
        put("en","quota_cooldown","⏳ The free usage limit was hit for a moment. It works again in about %s. Until then only pause, scroll, home and close work.");
        put("en","quota_sec","%d sec");
        put("en","quota_min","%d min");
        put("en","quota_min_sec","%d min %d sec");
        put("ja","quota_cooldown","⏳ 無料の使用上限に一時的に達しました。約%s後にまた使えます。それまでは一時停止・スクロール・ホーム・閉じるだけ使えます。");
        put("ja","quota_sec","%d秒");
        put("ja","quota_min","%d分");
        put("ja","quota_min_sec","%d分%d秒");
        put("my","quota_cooldown","⏳ အခမဲ့ အသုံးပြုမှု ကန့်သတ်ချက် ခဏ ကျော်သွားပါပြီ။ %s ခန့်အကြာတွင် ပြန်ရပါမည်။ ထိုအချိန်အတွင်း ရပ်ရန်၊ scroll၊ home၊ ပိတ်ရန်သာ ရပါမည်။");
        put("my","quota_sec","%d စက္ကန့်");
        put("my","quota_min","%d မိနစ်");
        put("my","quota_min_sec","%d မိနစ် %d စက္ကန့်");

        // 8.3 모델 분산: 서버 바쁨 + Groq 선택 폴백
        put("ko","busy_cooldown","⏳ AI 서버가 잠시 바빠요. 약 %s 뒤 다시 돼요. 그 동안은 일시정지·스크롤·홈·닫기만 돼요.");
        put("en","busy_cooldown","⏳ The AI server is busy for a moment. It works again in about %s. Until then only pause, scroll, home and close work.");
        put("ja","busy_cooldown","⏳ AIサーバーが一時的に混んでいます。約%s後にまた使えます。それまでは一時停止・スクロール・ホーム・閉じるだけ使えます。");
        put("my","busy_cooldown","⏳ AI ဆာဗာ ခဏ အလုပ်များနေပါတယ်။ %s ခန့်အကြာတွင် ပြန်ရပါမည်။ ထိုအချိန်အတွင်း ရပ်ရန်၊ scroll၊ home၊ ပိတ်ရန်သာ ရပါမည်။");
        put("ko","groq_api_key","Groq API 키 (선택)");
        put("ko","groq_save_key","Groq 키 저장하기");
        put("ko","groq_delete_btn","Groq 키 삭제하기");
        put("ko","groq_key_test_btn","🔍 Groq 키가 정상 작동하는지 테스트하기");
        put("ko","groq_key_testing","🔍 Groq 키를 테스트하고 있어요… 잠시만 기다려주세요.");
        put("ko","groq_key_test_ok","✅ Groq 키가 정상 작동해요");
        put("ko","groq_key_test_fail","❌ Groq 키 테스트 실패: %s");
        put("ko","groq_not_saved","○ Groq 키 없음 (선택 사항이에요. 없으면 Gemini만 써요)");
        put("ko","groq_status_saved","✅ Groq 키가 저장됐어요: %s");
        put("ko","groq_saved_ok","✅ Groq 키가 저장됐어요");
        put("ko","groq_deleted","Groq 키를 지웠어요. 이제 Gemini만 써요.");
        put("ko","groq_key_hint","넣어 두면 화면 판단을 Gemini와 Groq가 번갈아 나눠 하고, Gemini가 막혔을 때 Groq Whisper로 음성도 알아들어요. 키는 이 폰에만 저장돼요.");
        put("en","groq_api_key","Groq API key (optional)");
        put("en","groq_save_key","Save Groq key");
        put("en","groq_delete_btn","Delete Groq key");
        put("en","groq_key_test_btn","🔍 Test if the Groq key works");
        put("en","groq_key_testing","🔍 Testing the Groq key… please wait a moment.");
        put("en","groq_key_test_ok","✅ The Groq key works");
        put("en","groq_key_test_fail","❌ Groq key test failed: %s");
        put("en","groq_not_saved","○ No Groq key (optional; Gemini only)");
        put("en","groq_status_saved","✅ Groq key saved: %s");
        put("en","groq_saved_ok","✅ Groq key saved");
        put("en","groq_deleted","Groq key deleted. Gemini only now.");
        put("en","groq_key_hint","If set, Gemini and Groq take turns judging the screen, and Groq Whisper transcribes when Gemini is blocked. Stored only on this phone.");
        put("ja","groq_api_key","Groq APIキー（任意）");
        put("ja","groq_save_key","Groqキーを保存");
        put("ja","groq_delete_btn","Groqキーを削除");
        put("ja","groq_key_test_btn","🔍 Groqキーが正常に動くかテストする");
        put("ja","groq_key_testing","🔍 Groqキーをテストしています…少しお待ちください。");
        put("ja","groq_key_test_ok","✅ Groqキーは正常に動いています");
        put("ja","groq_key_test_fail","❌ Groqキーテスト失敗：%s");
        put("ja","groq_not_saved","○ Groqキーなし（任意です。なければGeminiのみ）");
        put("ja","groq_status_saved","✅ Groqキーを保存しました: %s");
        put("ja","groq_saved_ok","✅ Groqキーを保存しました");
        put("ja","groq_deleted","Groqキーを削除しました。Geminiのみ使います。");
        put("ja","groq_key_hint","入れると画面判断をGeminiとGroqが交代で分担し、Geminiが止まった時はGroq Whisperで聞き取ります。キーはこのスマホにだけ保存されます。");
        put("my","groq_api_key","Groq API key (ရွေးချယ်နိုင်)");
        put("my","groq_save_key","Groq key သိမ်းရန်");
        put("my","groq_delete_btn","Groq key ဖျက်ရန်");
        put("my","groq_key_test_btn","🔍 Groq key အလုပ်လုပ်မလုပ် စမ်းသပ်ရန်");
        put("my","groq_key_testing","🔍 Groq key ကို စမ်းသပ်နေပါတယ်… ခဏစောင့်ပါ။");
        put("my","groq_key_test_ok","✅ Groq key အလုပ်လုပ်ပါတယ်");
        put("my","groq_key_test_fail","❌ Groq key စမ်းသပ်မှု မအောင်မြင်ပါ - %s");
        put("my","groq_not_saved","○ Groq key မရှိပါ (ရွေးချယ်နိုင်သည်၊ Gemini သာ သုံးမည်)");
        put("my","groq_status_saved","✅ Groq key သိမ်းပြီးပါပြီ: %s");
        put("my","groq_saved_ok","✅ Groq key သိမ်းပြီးပါပြီ");
        put("my","groq_deleted","Groq key ဖျက်ပြီးပါပြီ။ Gemini သာ သုံးပါမည်။");
        put("my","groq_key_hint","ထည့်ထားရင် Gemini ကန့်သတ်ချက်/အလုပ်များလို့ ရပ်တဲ့အခါ Groq Whisper နဲ့ နားထောင်ပေးပါတယ်။ Key ကို ဒီဖုန်းတွင်သာ သိမ်းထားပါတယ်။");


        // 6.6: 사진/화면 비전 + 감성 필터
        put("ko","vision","📷 사진·화면 보고 답하기");
        put("ko","vision_desc","사진을 고르거나 카메라로 찍으면 Gemini가 보고 말풍선으로 답해요. 가게 사진이면 보이는 간판·메뉴·분위기를 설명하고, 맛집인지는 사진만으로 단정하지 않아요. 실시간 화면 공유는 아니고, 찍은 순간/고른 사진을 보는 방식이에요.");
        put("ko","vision_pick","🖼 사진 골라 물어보기");
        put("ko","vision_camera","📸 카메라로 찍어 물어보기");
        put("ko","vision_screen","👀 지금 화면 보고 답하기");
        put("ko","vision_edit","✨ 감성 필터로 편집하기");
        put("ko","vision_video_note","영상 편집(자르기·합치기)은 다음 단계예요. 지금은 사진 분석과 감성 필터 저장·공유까지 돼요.");
        put("ko","vision_choose","사진을 어떻게 가져올까요?");
        put("ko","vision_choose_pick","사진 고르기");
        put("ko","vision_choose_camera","카메라로 찍기");
        put("ko","vision_looking","👀 사진을 보고 있어요…");
        put("ko","vision_editing","✨ 감성 필터를 입히고 있어요…");
        put("ko","vision_saved","✅ 감성 필터 사진을 갤러리 Pictures/KaiVoice에 저장했어요. 공유할까요?");
        put("ko","vision_share","인스타그램/공유하기");
        put("ko","vision_close","닫기");
        put("ko","vision_cancelled","사진 선택을 취소했어요.");
        put("en","vision","📷 Ask about a photo or screen");
        put("en","vision_desc","Pick a photo or take one and Gemini answers in a speech bubble. For a shop photo it describes visible signs, menu and mood without claiming it is a great restaurant from the photo alone. This is not live screen sharing; it looks at the chosen or captured moment.");
        put("en","vision_pick","🖼 Pick a photo and ask");
        put("en","vision_camera","📸 Take a photo and ask");
        put("en","vision_screen","👀 Look at this screen");
        put("en","vision_edit","✨ Edit with a warm filter");
        put("en","vision_video_note","Video editing (trimming/joining) is the next step. For now: photo analysis plus warm-filter save/share.");
        put("en","vision_choose","How should I get the photo?");
        put("en","vision_choose_pick","Pick a photo");
        put("en","vision_choose_camera","Take a photo");
        put("en","vision_looking","👀 Looking at the photo…");
        put("en","vision_editing","✨ Applying the warm filter…");
        put("en","vision_saved","✅ Saved the filtered photo to Pictures/KaiVoice. Share it?");
        put("en","vision_share","Instagram / Share");
        put("en","vision_close","Close");
        put("en","vision_cancelled","Photo selection cancelled.");
        put("ja","vision","📷 写真・画面を見て答える");
        put("ja","vision_desc","写真を選ぶか撮影すると、Geminiが見て吹き出しで答えます。お店の写真では見える看板・メニュー・雰囲気を説明し、写真だけで名店とは断定しません。リアルタイム画面共有ではなく、その瞬間の写真を見ます。");
        put("ja","vision_pick","🖼 写真を選んで聞く");
        put("ja","vision_camera","📸 撮影して聞く");
        put("ja","vision_screen","👀 今の画面を見る");
        put("ja","vision_edit","✨ 暖かいフィルターで編集");
        put("ja","vision_video_note","動画編集（カット・結合）は次の段階です。今は写真分析とフィルター保存・共有までです。");
        put("ja","vision_choose","写真をどう取得しますか？");
        put("ja","vision_choose_pick","写真を選ぶ");
        put("ja","vision_choose_camera","撮影する");
        put("ja","vision_looking","👀 写真を見ています…");
        put("ja","vision_editing","✨ フィルターを適用しています…");
        put("ja","vision_saved","✅ Pictures/KaiVoiceに保存しました。共有しますか？");
        put("ja","vision_share","Instagram / 共有");
        put("ja","vision_close","閉じる");
        put("ja","vision_cancelled","写真選択をキャンセルしました。");
        put("my","vision","📷 ဓာတ်ပုံ/မျက်နှာပြင်ကို ကြည့်၍ ဖြေရန်");
        put("my","vision_desc","ဓာတ်ပုံရွေးပါ သို့မဟုတ် ရိုက်ပါ၊ Gemini က ကြည့်၍ စကားပြောပူဖောင်းဖြင့် ဖြေပါမည်။ ဆိုင်ဓာတ်ပုံဆိုလျှင် မြင်ရသော ဆိုင်းဘုတ်၊ မီနူးနှင့် ပတ်ဝန်းကျင်ကို ရှင်းပြပြီး ဓာတ်ပုံတစ်ခုတည်းဖြင့် အရသာကောင်းသည်ဟု မဆုံးဖြတ်ပါ။ တိုက်ရိုက်မျက်နှာပြင် မျှဝေခြင်း မဟုတ်ပါ။");
        put("my","vision_pick","🖼 ဓာတ်ပုံရွေး၍ မေးရန်");
        put("my","vision_camera","📸 ဓာတ်ပုံရိုက်၍ မေးရန်");
        put("my","vision_screen","👀 လက်ရှိမျက်နှာပြင်ကို ကြည့်ရန်");
        put("my","vision_edit","✨ နွေးထွေးသော filter ဖြင့် ပြင်ရန်");
        put("my","vision_video_note","ဗီဒီယိုပြင်ဆင်ခြင်း (ဖြတ်ခြင်း/ဆက်ခြင်း) သည် နောက်အဆင့်ဖြစ်သည်။ ယခု ဓာတ်ပုံခွဲခြမ်းခြင်းနှင့် filter သိမ်းဆည်း/မျှဝေခြင်းသာ ရပါသည်။");
        put("my","vision_choose","ဓာတ်ပုံကို မည်သို့ယူရမည်နည်း?");
        put("my","vision_choose_pick","ဓာတ်ပုံရွေးရန်");
        put("my","vision_choose_camera","ဓာတ်ပုံရိုက်ရန်");
        put("my","vision_looking","👀 ဓာတ်ပုံကို ကြည့်နေသည်…");
        put("my","vision_editing","✨ filter ထည့်နေသည်…");
        put("my","vision_saved","✅ Pictures/KaiVoice တွင် သိမ်းပြီးပါပြီ။ မျှဝေမလား?");
        put("my","vision_share","Instagram / မျှဝေရန်");
        put("my","vision_close","ပိတ်ရန်");
        put("my","vision_cancelled","ဓာတ်ပုံရွေးချယ်ခြင်းကို ပယ်ဖျက်လိုက်သည်။");

    }

    /** UI 문구: 선택 언어 -> 영어 폴백 */
    public static String s(String tag, String key) {
        String lang = localeFor(tag).getLanguage();
        Map<String, String> m = STR.get(lang);
        if (m != null && m.containsKey(key)) return m.get(key);
        Map<String, String> en = STR.get("en");
        if (en != null && en.containsKey(key)) return en.get(key);
        return key;
    }

    // ---- 음성 전용 명령 단어 ----
    public static boolean isStopWord(String text) {
        String t = text.trim().toLowerCase(Locale.ROOT);
        String[] words = {"종료","그만","멈춰","중단","끝","stop","quit","exit","終了","やめて","停止",
            "结束","停止","parar","detente","arrête","stopp","halt","остановись","стоп","रुको","بند",
            "dừng","berhenti","หยุด","ရပ်ပါ","ရပ်","tigil","dur","fermati","stoppen","zatrzymaj",
            "зупинись","থামো","رکو","توقف","berhenti"};
        for (String w : words) if (t.equals(w) || t.startsWith(w + " ") || t.endsWith(" " + w)) return true;
        return false;
    }

    public static Boolean parseYesNo(String text) {
        String t = text.trim().toLowerCase(Locale.ROOT);
        String[] yes = {"예","네","응","그래","실행","해줘","yes","yeah","ok","okay","はい","うん","是","好","可以",
            "sí","si","oui","ja","да","हाँ","نعم","có","ya","ใช่","ဟုတ်ကဲ့","oo","evet","sì","ja","tak",
            "так","হ্যাঁ","ہاں","بله","ya"};
        String[] no = {"아니오","아니","취소","하지마","no","nope","いいえ","やめて","否","不","不要","no","non",
            "nein","нет","नहीं","لا","không","tidak","ไม่","မဟုတ်ဘူး","hindi","hayır","no","nee","nie",
            "ні","না","نہیں","نه","tidak"};
        // 아니오를 먼저 본다: "실행하지마"가 "실행"으로 시작해 예로 읽히면 안 된다 (5.4)
        for (String w : no) if (t.equals(w) || t.startsWith(w)) return Boolean.FALSE;
        for (String w : yes) if (t.equals(w) || t.startsWith(w)) return Boolean.TRUE;
        return null;
    }
}
