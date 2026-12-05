# 🟩 Order Block screen (F&O boards और animated chart) — design

तारीख: 5 Dec 2026 (IST) · स्थिति: user की समीक्षा के लिए

## समझ

**User ने कहा:** order-block.com का chart अच्छा लगा: उसका animation और भाव जिस तरह दिखता है। "चारों बना दो"
(भाव का हरा/लाल चमकना और धड़कता बिंदु; order block की खिंचती, चमकती पट्टी; liquidity line के खिसकते डैश;
LIVE के पास भरती bar)। फिर: "Breakout और Support scan के बग़ल में एक tab बनाकर उसकी सारी चीज़ें डालो", "F&O
वाले 200 shares ही रखो", "(ख) बनाओ" (अलग पूरी screen), "ऐसा बनाना कि लगे कि वही है"।

**हमने देखा (5 Dec, उनका खुला home page और blog):** वह एक paid intraday terminal है:
- 200+ F&O शेयर हर मिनट दो board में rank होते हैं, Bullish और Bearish। Ranking की ताक़त = आज open से एक ही
  दिशा की चाल ÷ शेयर की औसत रोज़ की चाल। चाल तभी गिनी जाती है जब open के एक तरफ़ की दूरी दूसरी तरफ़ से दो गुना से
  ज़्यादा हो, वरना शेयर "Choppy" है।
- हर तरफ़ के top 20 के लिए आज की 5-minute candles पर order block chart बनता है: zone, Support, Resistance,
  Liquidity। शेयर पर tap करने से chart उसी page पर popup में खुलता है।
- Home page का नमूना chart (Sample) नकली ticks से चलता है: हर 0.65 सेकंड 1–3 पैसे।

**सफल तब:**
- ऊपर के chips में तीसरा chip "Order Block" दबाते ही एक अलग, गहरे terminal-जैसे रंग की screen खुले।
- उसमें F&O शेयरों के दो board हर मिनट असली भाव से बदलें।
- किसी शेयर पर tap करने पर उसका आज का 5-minute order block chart चारों animations के साथ खुले।
- पूरा अनुभव देखने में उस site जैसा लगे।

**जो नहीं चाहिए (anti-goals):**
- **नकली भाव:** animation के लिए भाव कभी नहीं हिलाया जाएगा। चमक सिर्फ़ असली नए भाव पर होगी।
- **उनकी पहचान की नकल:** उनका नाम या logo (हरी/लाल तीन पट्टियाँ), उनके वाक्य ("Confusion-free trading" वग़ैरह),
  उनकी images, videos या code नहीं लेंगे। Look-and-feel वही होगा: गहरा terminal, neon हरा/लाल, mono अंक, चमकती
  borders, वैसी ही चालें। पर सब app के अपने code, रंगों और शब्दों में बनेगा। "Order Block" आम trading शब्द है, chip
  और screen का नाम वही रहेगा।
- **Background ख़र्च:** screen न दिखे या बाज़ार बंद हो तो न कोई request जाए, न कोई animation चले।
- **App का अटकना:** board हर मिनट बदलता है, इसलिए 40 rows की list बिना अटके बदलनी चाहिए (#112 वाली ANR सीख)।
- **Yahoo की सीमा तोड़ना:** 429 आने पर हर request रुकेगी, जैसा `IntradayRepository` पहले से करता है।

**दायरे से बाहर:** journal (app में Trade log पहले से है), learning videos, community, notifications या
alerts, F&O के बाहर के शेयर, हर सौदे (tick) पर भाव, और broker feed।

## रास्ते (approaches)

**Screen कहाँ:**
1. **(क)** Main screen का तीसरा mode: list की जगह boards दिखें।
2. **(ख) — user ने चुना:** chip दबाने पर अलग पूरी screen (`OrderBlockActivity`) खुले और back से वापस आए। अपना
   गहरा रूप, अपना lifecycle और अपना live loop होगा, जिससे main screen की list और scan से कोई टकराव नहीं होगा।

**Board का data (user ने F&O के ~200 चुने):**
1. **हर मिनट Yahoo spark, 10 शेयर एक request में (चुना गया):** लगभग 20 छोटी requests हर मिनट। हर शेयर का
   आज का open दिन में एक बार उसके daily chart से लिया जाएगा, क्योंकि open दिन भर नहीं बदलता।
2. **हर शेयर का अलग chart हर मिनट:** 200 requests प्रति मिनट, Yahoo रोक देगा। नहीं चुना।
3. **Scan के 30 मिनट वाले data से:** उसमें आज का open, high और low नहीं होता, और board हर मिनट नहीं बदलता। नहीं चुना।

## Design

### 1. रास्ता और screen

- **Chip:** `activity_main.xml` के `scanModeChips` में तीसरा chip "Order Block" होगा, अपने icon के साथ।
  - यह checkable नहीं होगा। दबाने पर `OrderBlockActivity` खुलेगी, और Breakout/Support में से जो चुना है वही चुना
    रहेगा।
  - Back दबाने पर main screen वैसी ही मिलेगी।
- **Screen का रूप:** app का theme light हो या dark, यह screen हमेशा गहरे terminal रूप में दिखेगी।
  - **Background:** लगभग काला-नीला, बहुत हल्के grid के साथ।
  - **Cards:** गहरे, पतली border वाले।
  - **रंग:** Bull neon हरा, Bear लाल, teal, और liquidity के लिए amber।
  - **Fonts:** अंक `jetbrains_mono` में, शीर्षक `space_grotesk` में, Hindi `mukta` में। ये सब app में पहले से हैं,
    बाहर से कुछ नहीं आएगा।
- **ऊपर:** "Order Block · F&O" और back तीर।
  - बाज़ार खुला हो तो उसके नीचे "● LIVE 11:05" होगा: बिंदु के चारों ओर फैलता घेरा, और साथ में एक पतली bar (चाल घ)
    जो 60 सेकंड में भरती है। Board ताज़ा होते ही bar ख़ाली होकर फिर भरने लगेगी और समय आगे बढ़ जाएगा।
  - बाज़ार बंद हो तो "बाज़ार बंद · आख़िरी session 4 Dec" दिखेगा, बिना bar और बिना चाल के।
- **दो board, Bullish और Bearish:** फ़ोन पर दो कॉलम में, हर एक में 20 rows।
  - हर row में: क्रम (01…20), symbol, आज का बदलाव % (mono अंक), और एक bar जिसकी लंबाई उस board के सबसे ताक़तवर
    शेयर के मुक़ाबले है।
  - पहली 3 rows चमकती border वाले box में होंगी: यही चुनी हुई 3+3 की सूची है।
  - सबसे नीचे "Choppy: N शेयर" और कुल गिनती "F&O: 203 में से 187 के भाव मिले"।
- **Board की चालें:**
  - पहली बार दिखने पर rows नीचे से उभरें (एक-एक करके) और bars 0 से बढ़ें।
  - Bars पर रह-रहकर एक चमक दौड़े, हर row थोड़े अंतर से।
  - नंबर 1 की row की border धीरे-धीरे धड़कती चमक दे।
  - भाव बदलने पर उस row का खाना 0.9 सेकंड हरा या लाल चमके, और bar नई लंबाई तक सरके।
- **Board हर मिनट बदलता है:** rows की जगह बदल सकती है। List में 40 rows ही हैं, इसलिए diff (`DiffUtil`) सस्ता है।
  `ListUpdate.MOVES_MAX` = 200 से नीचे है, इसलिए #112 वाली दिक़्क़त नहीं आएगी।

### 2. ताक़त (strength) और ranking

हर शेयर के लिए `open`, `high`, `low`, `price` और औसत रोज़ की चाल `avg` चाहिए:
- `up = high − open`, `down = open − low`
- **Bullish:** `up > 2 × down` और `price > open` → ताक़त = `(price − open) / avg`
- **Bearish:** `down > 2 × up` और `price < open` → ताक़त = `(open − price) / avg`
- **वरना Choppy** (ताक़त 0)।
- **`avg`** = शेयर का ATR14, जो पिछले scan के `structure.atr14` से आएगा और रुपयों में होगा।
  - Scan न हुआ हो या उस शेयर का ATR न हो, तो वह शेयर board से बाहर रहेगा और गिनती में "ATR नहीं" लिखा आएगा।
  - कोई scan ही न हो, तो screen कहेगी "पहले एक scan करें"।
  - यह builder का call है: site पिछले ~50 दिन का औसत लेती है, हम ATR14 लेते हैं, जो app में पहले से है।
- **Ranking:** हर board ताक़त के हिसाब से ऊपर से नीचे, top 20।
- यह सब `OrderBlockBoard` (Android-free object) में होगा, unit tests के साथ।

### 3. Board का data

- **F&O सूची:** NSE के archives से `fo_mktlots.csv` (या उसी जगह की मौजूदा F&O सूची) दिन में एक बार आएगी, उसी
  तरीक़े से जिससे `NseScanner` पहले से `EQUITY_L.csv` लाता है।
  - न मिले तो app में रखी सूची काम आएगी: `assets/fno.json`, जो हर release में ताज़ा होगी।
  - NSE की किसी bot-जाँच को चकमा नहीं देंगे। Archive न खुले तो बस रखी सूची चलेगी।
  - Index (NIFTY, BANKNIFTY वग़ैरह) बाहर रहेंगे, सिर्फ़ शेयर।
- **आज का open:** हर शेयर के लिए दिन में एक बार Yahoo v8 chart `range=1d&interval=1d` से आएगा, जिसमें आज की daily
  candle का open, high और low है।
  - यह `IntradayRepository` की paced requests से होगा, इसलिए 200 requests में लगभग 20–40 सेकंड लगेंगे।
  - इस दौरान screen "203 में से 120 पढ़े" जैसी प्रगति दिखाएगी। Open दिन भर के लिए रखा जाएगा।
- **हर मिनट (screen दिखे और बाज़ार खुला हो):** Yahoo spark, 10 शेयर एक request में (मौजूदा
  `LiveQuotes.parseSpark` बढ़ाकर), जिससे भाव और दिन का high/low (`regularMarketDayHigh/Low`) आएगा।
  - अगर spark में ये न हों, तो high/low = daily candle के और अब तक देखे गए भावों का max/min।
  - Plan का पहला कदम CI में Yahoo spark का असली जवाब देखना है, ताकि यह पक्का हो।
- **बाज़ार बंद होने पर:** आख़िरी session का board एक बार बनेगा (उसी open/high/low/close से), फिर कोई refresh नहीं।
- **Data का अनुमान:** लगभग 20 requests प्रति मिनट; पहली बार का open अलग से लगभग 250 KB। असली नाप emulator पर लिया
  जाएगा और guide में लिखा जाएगा।

### 4. Chart popup (किसी row पर tap)

- **कैसे खुलेगा:** board के ऊपर नीचे से उठने वाली sheet, लगभग पूरी ऊँचाई की। Board पीछे दिखता रहेगा, जैसे site पर
  popup।
- **ऊपर:** "SBIN 842.35 +2.84%" (mono अंक), "#1 Bullish" का निशान, और "● LIVE" के साथ 15 सेकंड वाली भरती bar।
- **Data:** उस शेयर का मौजूदा `IntradayRepository.session` (1-minute candles और भाव), sheet खुली रहने पर हर
  15 सेकंड। 1-minute candles जोड़कर 5-minute candles बनेंगी।
- **Order block का नियम:** app का मौजूदा `SmartMoney.orderBlocks`, आज की 5-minute candles पर (lookback आज का पूरा
  दिन)।
  - Bullish board के शेयर के लिए: price के नीचे का सबसे ताज़ा खुला bullish block।
  - Bearish के लिए: price के ऊपर का सबसे ताज़ा खुला bearish block।
- **Levels** (`OrderBlockSetup`, Android-free, tests के साथ)। Swing point = 5-minute candle जो दोनों तरफ़ 2-2
  candles से ऊँची या नीची हो।
  - **Zone:** block का low–high।
  - **Resistance (bullish):** price के ऊपर का सबसे पास का swing high जिस पर भाव लौटा नहीं, या दिन का high।
  - **Support:** zone के नीचे का सबसे पास का swing low।
  - **Liquidity:** उसके नीचे का अगला swing low, या दिन का low। यहीं stops जमा होते हैं।
  - **Bearish** में सब उल्टा।
  - **Entry** = zone का ऊपरी किनारा, **Stop** = zone के पार, थोड़ा buffer लेकर, **Target** = Resistance,
    **R:R** = (Target − Entry) / (Entry − Stop)।
- **कोई खुला block न हो:** candles और levels फिर भी दिखेंगे, साथ में "अभी कोई खुला order block नहीं बना"।
- **Chart का रूप** (नया `OrderBlockChartView`, एक custom View):
  - candles हरी/लाल, हल्का grid, बाएँ भाव, नीचे समय।
  - Levels पतली dashed lines के रूप में, अपने label के साथ: "Resistance 848.60"।
  - Zone एक भरी हुई पट्टी, जो block की candle से दाएँ किनारे तक खिंचती है।
  - दिन में पहले बने blocks बिना label के धुँधले boxes में।
- **चारों चालें:**
  - **(क) भाव:** नए भाव पर ऊपर का भाव 0.9 सेकंड हरा (ऊपर) या लाल (नीचे) होकर वापस आएगा। आख़िरी भाव पर बिंदु के
    चारों ओर हर 2.2 सेकंड फैलता, फीका होता घेरा, और बिंदु से दाएँ किनारे तक बिंदीदार "अभी" line। आख़िरी (बनती)
    candle नए भाव के साथ बढ़ेगी।
  - **(ख) Zone:** sheet खुलते ही पट्टी 1.2 सेकंड में बाएँ से दाएँ खिंचेगी और 0.9 सेकंड पर उसका label उभरेगा।
    फिर हर लगभग 4 सेकंड पट्टी में रोशनी की एक लहर बाएँ से दाएँ गुज़रेगी।
  - **(ग) Liquidity:** amber dashed line के डैश लगातार बाईं ओर खिसकेंगे (1.6 सेकंड में एक डैश), और एक चमकती
    चिंगारी line पर बाएँ से दाएँ दौड़ेगी।
  - **(घ) LIVE bar:** 15 सेकंड में भरेगी और नया भाव आते ही ख़ाली होगी।
- **नीचे:** Entry, Stop, Target और R:R mono अंकों में। एक छोटा note: "यह सलाह नहीं, सिर्फ़ chart का हिसाब है"।

### 5. Animations के नियम

- सब animations `ValueAnimator` या `postInvalidateOnAnimation` से चलेंगे। Screen या sheet `onStop` होते ही रुकेंगे,
  `onStart` पर फिर चलेंगे। बाज़ार बंद हो तो लगातार चलने वाली चालें नहीं चलेंगी; बस एक बार की खिंचाई और उभार होंगे।
- Android की "animations हटाओ" setting (animator duration scale 0) पर सब स्थिर दिखेगा।
- Main thread पर हर frame हल्का रहेगा: paths और levels भाव बदलने पर ही दोबारा बनेंगे, हर frame पर नहीं।

### 6. App के नियम (CLAUDE.md)

- `changelog.json` में नई entry: पिछली entry पर 1.2.155, नई पर `""`, आज की तारीख, और Hindi lines।
- **Guide** (`assets/guide/index.html`) में नया हिस्सा "Order Block screen":
  - कहाँ मिलेगी, board का हर अंक क्या है, ताक़त का हिसाब एक असली उदाहरण से, chart की हर line क्या है, और चारों
    चालों का मतलब।
  - सावधानी: अनुमान है, सलाह नहीं, और F&O में जोखिम।
  - दो screenshots `assets/guide/img/` में (360px JPEG): board और chart।
  - शब्दकोश में: Order block, Liquidity, Choppy, ताक़त, R:R, F&O। आम सवाल भी जुड़ेंगे।
  - विषय-सूची साथ में अपडेट होगी।
  - `GuideAssetTest` pass होना चाहिए।
- Strings Hindi (`values`, `values-hi`) और English (`values-en`) में।

### 7. जाँच

- **JVM unit tests:**
  - `OrderBlockBoard`: ताक़त, Choppy का 2× नियम, ranking, ATR न होने पर।
  - 5-minute जोड़ (1-minute से)।
  - `OrderBlockSetup`: swing points, levels, R:R, block न होने पर।
  - F&O CSV पढ़ना।
  - spark meta के नए fields।
- **CI:** `android`, `check`, `apk`।
- **Emulator check (अस्थायी, merge से पहले हटेगा):**
  - Clock बाज़ार के समय पर रखकर screen खोलना, boards बनना, एक मिनट बाद बदलना, row पर tap और chart।
  - Screenshots और लगभग 10 सेकंड की recording, ताकि चालें दिखें। HangWatch note और skipped frames।
  - Data का नाप।
  - User को दिखाकर ही merge, उनके "merge karo" पर।

## Builder पर छोड़ा

- Exact रंग, spacing, दो कॉलम की चौड़ाई, और animations की exact curves, ऊपर की timings के आसपास।
- F&O सूची का exact NSE archive पता, अगर `fo_mktlots.csv` बदल गया हो।
- Zone के पार stop का buffer, जैसे zone की ऊँचाई का 10% या 0.05%।
