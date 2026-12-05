# 🔴 Live भाव और आज का chart — design

तारीख: 5 Dec 2026 (IST) · स्थिति: user की समीक्षा के लिए

## समझ

**User ने कहा:** "सब app कैसे खोलते ही live रहते हैं, current rate और chart के साथ, वैसा ही।" यानी app खोलते ही
भाव और chart अपने-आप चलते दिखें, Kite/Groww की तरह, button दबाए बिना।

**User ने चुना:** पहले मुफ़्त Yahoo से (कोई login या ख़र्च नहीं); broker (Angel One / Upstox) का live feed बाद में,
अलग काम के तौर पर, इसी के ऊपर।

**मान्यताएँ (user सुधार सकते हैं):** "live" का मतलब है जो screen पर दिख रहा है उसका भाव और आज की चाल; score,
signals और ranking पूरे scan से ही बनते रहेंगे (वे candle के बंद होने पर बदलते हैं, हर सेकंड नहीं)।

**सफल तब:** बाज़ार के समय (9:15–15:30, कारोबारी दिन) app खोलते ही screen के cards और watchlist के भाव और "आज"
का बदलाव हर लगभग 30 सेकंड, और खुले शेयर का भाव और आज का chart हर लगभग 15 सेकंड पर अपने-आप बदले; साथ में साफ़
लिखा हो कि भाव कितने बजे का है। App पीछे जाते ही यह सब रुक जाए।

**जो नहीं चाहिए (anti-goals):**
- App फिर से अटके ("isn't responding"): live update से list बार-बार दोबारा filter/sort न हो।
- List उँगली के नीचे खिसके: भाव बदलने से cards की जगह न बदले।
- Background में CPU या battery ख़र्च (Android ने 17 Nov को इसी पर app बंद किया था): app screen पर न हो तो कोई
  live request नहीं।
- Yahoo की सीमा तोड़कर चल रहे scan को धीमा करना या 429 (बहुत ज़्यादा requests) खाना।
- पुराना भाव live बताकर दिखाना: हर live भाव के साथ उसका समय।

**दायरे से बाहर:** हर सौदे (tick) पर भाव; सारे 2,600 शेयर एक साथ live; live score/ranking; broker feed (अगला काम);
Paper Trading (उसका अपना 30 सेकंड वाला refresh पहले से है)।

## रास्ते (approaches)

1. **मुफ़्त Yahoo, सिर्फ़ screen पर दिख रहा (चुना गया):** app खुला हो तो दिख रहे cards, watchlist और खुले शेयर के भाव
   बार-बार Yahoo से। मुफ़्त और सबके लिए; हर सौदे पर नहीं, कुछ सेकंड से ~1 मिनट पीछे हो सकता है।
2. **Broker का live feed (बाद में):** Angel One SmartAPI या Upstox का streaming feed, user की अपनी API key से
   login। Kite जैसा हर सौदे पर भाव; काम बड़ा, और app broker login रखेगा। इस design का "भाव का स्रोत" ऐसा बनेगा कि
   broker feed बाद में उसी जगह लग सके।
3. **Paid data कंपनी:** हर महीने का ख़र्च; user ने नहीं चुना।

User ने चुना: पहले 1, बाद में 2।

## हिस्सा 1: live भाव कहाँ से (`LiveQuotes`)

- नया `LiveQuotes` (Android-free हिस्सा अलग, ताकि test हो सके): symbol → `{price, previousClose, at}`.
- **Yahoo endpoint:** पहले एक request में कई शेयर (`/v7/finance/spark?symbols=…` या `/v8/finance/spark`,
  ~20 symbols तक) आज़माया जाए; अगर वह बिना crumb जवाब न दे, तो हर शेयर का `/v8/finance/chart/{ticker}?range=1d&interval=1m`
  (scan वाला ही), जिसके `meta.regularMarketPrice`, `chartPreviousClose` और `regularMarketTime` से भाव, पिछला बंद
  और समय। कौन-सा चलेगा, यह emulator (GitHub runner) पर जाँचकर तय होगा, क्योंकि यहाँ के container से Yahoo नहीं खुलता।
- **Data का ख़र्च:** list के लिए सबसे छोटा जवाब (spark, या `range=1d&interval=1d`, ~2 KB प्रति शेयर): 30 शेयर हर 30
  सेकंड ≈ 120 KB प्रति मिनट, पूरा session app खुला रहे तो ~45 MB। खुले शेयर का 1-minute chart ~25 KB हर 15 सेकंड ≈
  6 MB प्रति घंटा। (मेरा अनुमान; emulator पर नापकर guide में लिखा जाएगा।)
- **रफ़्तार:** IntradayRepository वाले `RateGate` से; 429 आए तो सारी live requests कुछ सेकंड रुकें (जैसे अभी)।
- **Scan चल रहा हो तो:** list का live refresh रुका रहे (scan ख़ुद ताज़ा भाव ला रहा है और Yahoo की सीमा उसे चाहिए);
  खुले शेयर का 15 सेकंड वाला refresh चलता रहे (एक request, असर नगण्य)।
- **कब चले:** सिर्फ़ जब MainActivity screen पर हो (`STARTED`) और `MarketClock.isOpen`। बाज़ार बंद हो तो कोई request
  नहीं; आख़िरी भाव "बाज़ार बंद" के साथ।

## हिस्सा 2: list और watchlist

- हर ~30 सेकंड: screen पर दिख रहे cards (RecyclerView की पहली से आख़िरी दिखती position) और watchlist के शेयर,
  ज़्यादा से ज़्यादा ~30 symbols।
- **List की क्रम-व्यवस्था नहीं बदलेगी:** live भाव `ScanUiState` में अलग map (`live`) में रहेंगे; filter, sort और
  memo (`ListRows`) पुराने scan के भाव पर ही चलेंगे। Adapter को भेजते समय सिर्फ़ दिख रही rows के price और
  `change1d` live भाव से बदले जाएँ, ताकि DiffUtil सिर्फ़ उन्हीं cards को दोबारा बनाए।
- Card पर: भाव और "आज" का बदलाव (रंग के साथ), जैसे अभी; ऊपर की पट्टी में एक छोटा "🔴 LIVE 10:42" (आख़िरी live
  भाव का समय)। भाव 2 मिनट से पुराना हो जाए (internet गया) तो "LIVE" हटे।
- Score, tier, signals, RVOL: अगले पूरे scan तक वही (card पर कोई झूठा live score नहीं)।

## हिस्सा 3: खुला शेयर (detail)

- हर ~15 सेकंड उस शेयर का `range=1d&interval=1m` (Order Flow वाला `IntradayRepository.minutes`, cache 15 सेकंड)।
- **Header:** भाव और आज का बदलाव live; उसके नीचे "LIVE · 10:42:15" (Yahoo का समय)।
- **Chart:** chart card में दो chip — **आज** (1-minute भाव की रेखा, 9:15 से अब तक, पिछले बंद की धुँधली रेखा के साथ)
  और **3 महीने** (अभी वाला daily chart)। बाज़ार खुला हो तो "आज" पहले से चुना; बंद हो तो "3 महीने"।
- **Order Flow tab** खुला हो तो हर 60 सेकंड ताज़ा (नई 1-minute candles आती हैं)।
- Trade window और Intraday call: अभी जैसे (खोलने पर एक बार); इस काम में नहीं।

## हिस्सा 4: रुकना और गड़बड़ी

- Activity `STOPPED` होते ही सारे live loops रद्द (lifecycle `repeatOnLifecycle(STARTED)`), detail sheet बंद होते ही
  उसका loop रद्द।
- हर network call IO पर; main thread पर सिर्फ़ छोटा map लगाना। Request fail हो तो पिछला भाव रहे, अगली बारी में फिर।
- HangWatch (PR 111) इसी के साथ रहेगा, ताकि live update से अटकना हो तो उसकी जगह रिपोर्ट में आए।

## Guide, changelog, जाँच

- Guide: नया हिस्सा "Live भाव" (कहाँ दिखता है, LIVE का समय, कितनी देर में बदलता है, कब रुकता है, हर सौदे पर क्यों
  नहीं, data कितना लगता है), detail के chart में "आज / 3 महीने" का screenshot; शब्दकोश में "Live भाव", आम सवाल
  "भाव Kite से अलग/पीछे क्यों?"।
- Changelog की नई entry।
- Unit tests: Yahoo जवाब से quote पढ़ना, live overlay से list का क्रम न बदलना, बाज़ार बंद पर कोई request नहीं,
  पुराना भाव LIVE न दिखे।
- Emulator जाँच (बाज़ार के समय, IST 9:15–15:30, या घड़ी बदलकर): cards और detail के भाव बदलते दिखें, screenshots;
  app पीछे जाने पर requests रुकें; list scroll करते समय "Skipped frames" न बढ़ें।

## Builder पर छोड़ा

Yahoo का कौन-सा endpoint (हिस्सा 1 की जाँच के बाद); सटीक refresh समय (15/30/60 सेकंड के आसपास); "आज" वाले chart
का रंग और रेखा की मोटाई (मौजूदा PriceChartView से मेल खाती); LIVE पट्टी की जगह।
