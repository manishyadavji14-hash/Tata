package com.livechart.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf

/** True when the user picked Hindi in Settings. */
val LocalHindi = compositionLocalOf { false }

/** Translates an English UI string. Unknown strings are shown in English. */
@Composable
fun t(en: String): String = Lang.t(LocalHindi.current, en)

object Lang {
    fun t(hindi: Boolean, en: String): String {
        val base = EN[en] ?: en
        return if (hindi) HI[en] ?: base else base
    }

    /** Long English texts referenced by key. */
    private val EN = mapOf(
        "AI_HELP" to "I can answer that with an AI model. Open AI settings (top right) to add your own API key or download the offline model. Without them I can still: find trains between two stations (\"Orai to Bhopal\"), give a train's live status (\"Where is 12801?\"), and explain your chart with the quick questions.",
        "AI_INTRO" to "Ask in English or Hindi. Examples:\n• Orai to Bhopal — lists trains and checks vacant seats only on trains whose chart is out\n• Where is 12801?\n• Which seat is best for me? (uses the chart you searched)\nEverything you search in Seats is shared with the assistant so it can explain it.",
        "CHART_INFO" to "Chart 1 is prepared about 4 hours before the train leaves its first station. Chart 2 is prepared about 30 minutes before departure, after current booking and cancellations. Big stations down the route make their own charts, so vacancies can change at each charting station.",
        "LEGAL_PRIVACY" to """
Livechart does not ask you to log in and does not collect personal data.

What stays on your phone: recent searches, saved PNRs, seat-search history, chart snapshots, alarms and settings. You can delete them from the app or by clearing app data.

What is sent over the internet: train numbers, station codes, dates and PNR numbers you enter are sent only to official Indian Railways services (irctc.co.in, indianrail.gov.in, enquiry.indianrail.gov.in) to fetch the information you asked for.

Location: the Speedometer uses GPS only while that screen is open. Location is never stored or sent anywhere.

No ads, no analytics, no payment information.
""".trimIndent(),
        "LEGAL_DISCLAIMER" to """
Livechart is an informational app. It is not affiliated with, endorsed by, or connected to IRCTC, CRIS or Indian Railways.

Data comes from public Indian Railways services and may be late, incomplete or wrong. Vacant berths shown after charting may be allotted by the TTE to RAC or waiting-list passengers at any time. Live running status and platforms can change without notice.

Livechart does not book tickets, reserve seats or guarantee confirmation. Always follow railway staff and official announcements.
""".trimIndent(),
        "LEGAL_TERMS" to """
By using Livechart you agree that:

1. The app is provided "as is", free of charge, without any warranty.
2. You use the information at your own risk. The developers are not responsible for missed trains, fines, or any loss.
3. Sitting in a berth that is not allotted to you needs the TTE's permission. Travelling in a higher class needs a valid ticket or paying the fare difference.
4. You will not use the app to overload or misuse Indian Railways services.
""".trimIndent(),
    )

    private val HI: Map<String, String> = mapOf(
        // Navigation
        "Home" to "होम", "Live" to "लाइव", "Seats" to "सीट", "PNR" to "PNR", "Trips" to "यात्राएँ",
        "Back" to "वापस", "Close" to "बंद करें", "Clear" to "साफ़ करें", "Remove" to "हटाएँ", "Share" to "शेयर",
        "Refresh" to "रीफ़्रेश", "Settings" to "सेटिंग्स", "Swap" to "बदलें",
        // Home
        "Find vacant berths after the chart" to "चार्ट के बाद खाली बर्थ खोजें",
        "Train no. or name for live status" to "लाइव स्टेटस के लिए ट्रेन नंबर या नाम",
        "From station" to "कहाँ से", "To station" to "कहाँ तक", "Find trains" to "ट्रेन खोजें",
        "Live station" to "लाइव स्टेशन", "Trains arriving at a station, with platform and delay" to "स्टेशन पर आने वाली ट्रेनें, प्लेटफ़ॉर्म और देरी के साथ",
        "Services" to "सेवाएँ", "Vacant seats" to "खाली सीटें", "Live status" to "लाइव स्टेटस", "PNR status" to "PNR स्टेटस",
        "Deboarding chart" to "उतरने वालों का चार्ट", "Trains between" to "स्टेशनों के बीच ट्रेनें", "Speedometer" to "स्पीडोमीटर",
        "Chart coming up" to "चार्ट आने वाला है", "For trains you searched recently" to "हाल में खोजी गई ट्रेनों के लिए",
        "Charts come out 4–8 hours before the train leaves its first station." to "चार्ट ट्रेन के पहले स्टेशन से छूटने के 4–8 घंटे पहले बनता है।",
        "Leaves" to "छूटेगी", "at" to "समय", "Chart may be out now" to "चार्ट अब बन चुका हो सकता है", "Chart expected" to "चार्ट संभावित",
        "in" to "में", "Find vacant seats" to "खाली सीटें खोजें", "Alert me" to "सूचना दें", "Alert on" to "सूचना चालू",
        "SEARCH HISTORY" to "खोज इतिहास",
        "Livechart shows public Indian Railways data for information only. Not affiliated with IRCTC or Indian Railways." to
            "Livechart केवल जानकारी के लिए भारतीय रेल का सार्वजनिक डेटा दिखाता है। IRCTC या भारतीय रेल से संबद्ध नहीं।",
        // Pickers
        "Train No. / Train Name" to "ट्रेन नंबर / ट्रेन का नाम", "Station name" to "स्टेशन का नाम", "No trains found" to "कोई ट्रेन नहीं मिली",
        "Use this station code" to "यह स्टेशन कोड इस्तेमाल करें",
        // Live
        "Live train status" to "ट्रेन की लाइव स्थिति", "Station alarms" to "स्टेशन अलार्म", "Alarm done" to "अलार्म पूरा",
        "min before arrival" to "मिनट पहुँचने से पहले", "Recent trains" to "हाल की ट्रेनें", "Show raw data" to "कच्चा डेटा दिखाएँ",
        "Alarm" to "अलार्म", "Coach" to "कोच", "Today" to "आज", "Yesterday" to "कल (बीता)", "Tomorrow" to "कल",
        "Wake me before this station" to "इस स्टेशन से पहले जगाएँ", "Get directions" to "रास्ता देखें", "Coach position here" to "यहाँ कोच की स्थिति",
        "Wake me before" to "इससे पहले जगाएँ", "Arrival" to "आगमन", "Station" to "स्टेशन", "Departure" to "प्रस्थान", "Platform" to "प्लेटफ़ॉर्म",
        "Source" to "शुरुआत", "Destination" to "गंतव्य", "Coach position at" to "कोच की स्थिति", "Engine is on the left. Scroll sideways." to "इंजन बाईं ओर है। दाएँ-बाएँ स्क्रॉल करें।",
        "Coach position not available." to "कोच की स्थिति उपलब्ध नहीं।", "Raw data" to "कच्चा डेटा",
        "On time" to "समय पर",
        // Board
        "To Station (Optional)" to "गंतव्य स्टेशन (वैकल्पिक)", "All" to "सभी", "Local" to "लोकल", "Non Local" to "नॉन लोकल",
        "Next" to "अगले", "hours" to "घंटे", "SCHEDULED" to "निर्धारित", "EXPECTED" to "संभावित", "No trains in this time window." to "इस समय में कोई ट्रेन नहीं।",
        "CANCELLED" to "रद्द", "DIVERTED" to "मार्ग बदला", "DEPARTED" to "छूट गई", "ARRIVED" to "पहुँच गई", "trains" to "ट्रेनें", "Exp" to "संभावित",
        // PNR / trips
        "10-digit PNR" to "10 अंकों का PNR", "Indian Railways asks a small sum to prove you are a person. Type the answer." to
            "भारतीय रेल यह जाँचने के लिए छोटा सा जोड़ पूछती है कि आप इंसान हैं। उत्तर लिखें।",
        "Captcha" to "कैप्चा", "New picture" to "नई तस्वीर", "Answer" to "उत्तर", "Check PNR" to "PNR जाँचें", "Chart" to "चार्ट", "Fare" to "किराया",
        "Booking status" to "बुकिंग स्थिति", "Current status" to "वर्तमान स्थिति",
        "RAC or waiting list? After the chart is prepared, use Find vacant seats to see empty berths you can ask the TTE for." to
            "RAC या वेटिंग? चार्ट बनने के बाद 'खाली सीटें खोजें' से वे बर्थ देखें जो आप TTE से माँग सकते हैं।",
        "Saved PNRs" to "सहेजे गए PNR", "PNRs you check are saved here." to "आप जो PNR जाँचते हैं वे यहाँ सहेजे जाते हैं।", "Last status" to "पिछली स्थिति",
        "Seat searches" to "सीट खोजें", "Journeys you search for vacant seats appear here." to "जिन यात्राओं के लिए आपने खाली सीट खोजी, वे यहाँ दिखेंगी।",
        "dep" to "प्रस्थान", "Chart alert" to "चार्ट सूचना",
        "PNR must be 10 digits." to "PNR 10 अंकों का होना चाहिए।", "Type the answer shown in the picture." to "तस्वीर में दिखाया उत्तर लिखें।",
        "Captcha not matched" to "कैप्चा का उत्तर गलत है। फिर कोशिश करें।",
        // Settings
        "GENERAL" to "सामान्य", "Language" to "भाषा", "Choose app language" to "ऐप की भाषा चुनें", "SUPPORT" to "सहायता",
        "Share App" to "ऐप शेयर करें", "Share Livechart with friends and family" to "Livechart दोस्तों और परिवार से शेयर करें",
        "Find vacant train berths after chart preparation with Livechart:" to "Livechart से चार्ट बनने के बाद खाली बर्थ खोजें:",
        "NOTIFICATIONS" to "सूचनाएँ", "Notifications" to "सूचनाएँ", "Chart alerts and station alarms" to "चार्ट सूचना और स्टेशन अलार्म",
        "Journey reminders" to "यात्रा रिमाइंडर", "Notify about an hour before departure" to "प्रस्थान से लगभग एक घंटा पहले बताएँ",
        "LEGAL" to "कानूनी", "Privacy Policy" to "गोपनीयता नीति", "How we handle your data" to "हम आपका डेटा कैसे संभालते हैं",
        "Disclaimer" to "अस्वीकरण", "Data accuracy and limitations" to "डेटा की सटीकता और सीमाएँ", "Terms & Conditions" to "नियम और शर्तें",
        "Rules for using Livechart" to "Livechart इस्तेमाल के नियम", "Version" to "संस्करण", "Made in India" to "भारत में बना",
        "The speedometer uses your phone's GPS. Location stays on the phone." to "स्पीडोमीटर फ़ोन का GPS इस्तेमाल करता है। लोकेशन फ़ोन में ही रहती है।",
        "Allow location" to "लोकेशन की अनुमति दें", "Max km/h" to "अधिकतम km/h", "Avg km/h" to "औसत km/h", "GPS accuracy" to "GPS सटीकता",
        "Waiting for GPS… sit near a window." to "GPS का इंतज़ार… खिड़की के पास बैठें।", "Reset" to "रीसेट",
        // Notifications
        "Chart prepared" to "चार्ट बन गया", "Tap to find vacant berths for your journey." to "अपनी यात्रा के लिए खाली बर्थ देखने के लिए टैप करें।",
        "Wake up! Your station is near" to "उठिए! आपका स्टेशन पास है", "expected in" to "पहुँचने में", "min" to "मिनट", "arriving now" to "अभी पहुँच रही है",
        "Journey reminder" to "यात्रा रिमाइंडर", "leaves" to "छूटेगी",
        // Seat finder
        "Find empty berths after chart preparation and plan seat changes to reach your station." to "चार्ट के बाद खाली बर्थ खोजें और अपने स्टेशन तक सीट बदलने की योजना बनाएँ।",
        "Train number" to "ट्रेन नंबर", "Loading route…" to "रूट लोड हो रहा है…", "Type 5 digits" to "5 अंक लिखें", "Retry" to "फिर कोशिश करें",
        "Journey date (at your boarding station)" to "यात्रा तिथि (आपके चढ़ने के स्टेशन पर)", "From (boarding)" to "कहाँ से (चढ़ना)",
        "To (destination)" to "कहाँ तक (गंतव्य)", "Tap to choose" to "चुनने के लिए टैप करें", "Enter train first" to "पहले ट्रेन लिखें",
        "Your ticket class (preferred in plans)" to "आपके टिकट की श्रेणी (योजना में प्राथमिकता)", "Any" to "कोई भी",
        "Find vacant seats " to "खाली सीटें खोजें", "Loading…" to "लोड हो रहा है…",
        "Livechart only reads the public IRCTC reservation chart. It does not book tickets or guarantee a seat; the TTE allots berths. Not affiliated with IRCTC or Indian Railways. No login, no personal data collected." to
            "Livechart केवल IRCTC का सार्वजनिक आरक्षण चार्ट पढ़ता है। यह टिकट बुक नहीं करता और सीट की गारंटी नहीं देता; बर्थ TTE देता है। IRCTC या भारतीय रेल से संबद्ध नहीं। कोई लॉगिन नहीं, कोई निजी डेटा नहीं।",
        "Boarding station" to "चढ़ने का स्टेशन", "Destination station" to "गंतव्य स्टेशन", "Station name or code" to "स्टेशन का नाम या कोड",
        "Plan" to "योजना", "Full seats" to "पूरी सीट", "Deboarding" to "उतरने वाले", "Coaches" to "कोच", "Charts" to "चार्ट",
        "full-route berths" to "पूरे रास्ते की बर्थ", "seat plans" to "सीट योजनाएँ", "part-route berths" to "आधे रास्ते की बर्थ",
        "Your ticket class" to "आपके टिकट की श्रेणी", "Whole journey" to "पूरी यात्रा", "No seat change" to "सीट नहीं बदलनी",
        "Same coach" to "एक ही कोच", "Same class" to "एक ही श्रेणी", "Any class" to "कोई भी श्रेणी",
        "Stay in one coach, change berth only if needed" to "एक ही कोच में रहें, ज़रूरत हो तभी बर्थ बदलें",
        "Any coach of one class, e.g. Sleeper to Sleeper" to "एक श्रेणी का कोई भी कोच, जैसे स्लीपर से स्लीपर",
        "Mix classes and coaches to cover the most distance" to "ज़्यादा दूरी के लिए अलग श्रेणी और कोच मिलाएँ",
        "Sitting in another class needs the TTE's permission and may need a fare difference." to "दूसरी श्रेणी में बैठने के लिए TTE की अनुमति और किराया अंतर लग सकता है।",
        "No vacant berth touches your stretch in this chart. Check again after the next chart (Charts tab)." to "इस चार्ट में आपके रास्ते पर कोई खाली बर्थ नहीं। अगले चार्ट के बाद फिर देखें (चार्ट टैब)।",
        "No single berth is free for your whole stretch. See the Plan tab for seat-change plans." to "पूरे रास्ते के लिए कोई एक बर्थ खाली नहीं। सीट बदलने की योजना के लिए 'योजना' टैब देखें।",
        "Berths that become free at each station when passengers get off. Stations between your boarding and destination are highlighted." to
            "हर स्टेशन पर यात्रियों के उतरने से खाली होने वाली बर्थ। आपकी यात्रा के बीच के स्टेशन हाइलाइट हैं।",
        "No deboarding vacancies in this chart." to "इस चार्ट में उतरने से खाली होने वाली कोई बर्थ नहीं।",
        "Arr" to "आगमन", "berths free from here" to "बर्थ यहाँ से खाली", "till" to "तक",
        "Which chart" to "कौन सा चार्ट", "Latest" to "नवीनतम", "Chart 1" to "चार्ट 1", "Chart 2" to "चार्ट 2",
        "Auto-refresh every 5 minutes" to "हर 5 मिनट में अपने-आप रीफ़्रेश", "Works while the app stays open" to "ऐप खुला रहने तक काम करता है",
        "No saved snapshots yet." to "अभी कोई स्नैपशॉट नहीं।", "No change from previous" to "पिछले से कोई बदलाव नहीं",
        "Take" to "लें", "Move to" to "यहाँ जाएँ", "No vacant berth found" to "कोई खाली बर्थ नहीं मिली", "Your destination" to "आपका गंतव्य",
        "sit till" to "तक बैठें", "(berth stays free after your stop)" to "(आपके स्टेशन के बाद भी बर्थ खाली)",
        "Stay on your own ticket till" to "अपने टिकट पर रहें, स्टेशन तक:",
        "or ask the TTE" to "या TTE से पूछें",
        "Lower" to "लोअर", "Middle" to "मिडिल", "Upper" to "अपर", "Side lower" to "साइड लोअर", "Side upper" to "साइड अपर",
        "Destination must come after the boarding station on this train's route." to "गंतव्य स्टेशन इस ट्रेन के रूट पर चढ़ने के स्टेशन के बाद होना चाहिए।",
        "Free for your whole journey" to "पूरी यात्रा के लिए खाली", "Free for part of your journey" to "यात्रा के कुछ हिस्से के लिए खाली",
        "Chart history on this phone" to "इस फ़ोन पर चार्ट इतिहास", "Covers" to "कवर", "seat changes" to "बार सीट बदलनी",
        "from engine" to "इंजन से", "Updated" to "अपडेट", "Showing chart" to "दिखाया गया चार्ट", "charted at" to "चार्ट स्टेशन",
        "next chart at" to "अगला चार्ट", "not prepared" to "नहीं बना", "not prepared yet" to "अभी नहीं बना", "Berth" to "बर्थ",
        "Arrive" to "पहुँचें", "Vacant seat finder" to "खाली सीट खोजक",
        "Train" to "ट्रेन", "Upcoming trains at a station" to "स्टेशन पर आने वाली ट्रेनें", "Trains in the next" to "अगले इतने समय की ट्रेनें",
        "Show trains" to "ट्रेनें दिखाएँ", "Recent stations" to "हाल के स्टेशन", "Live Running Status" to "लाइव रनिंग स्टेटस",
        "Track in notification bar" to "नोटिफ़िकेशन बार में ट्रैक करें", "Stop notification tracking" to "नोटिफ़िकेशन ट्रैकिंग बंद करें",
        "Train speed" to "ट्रेन की रफ़्तार", "Tracking" to "ट्रैकिंग", "From your phone's GPS" to "आपके फ़ोन के GPS से",
        "waiting for GPS…" to "GPS का इंतज़ार…", "Max Speed" to "अधिकतम रफ़्तार", "Train is here" to "ट्रेन यहाँ है", "At this station" to "इस स्टेशन पर",
        "passing stations" to "बिना रुके स्टेशन", "Names of passing stations are not available for this train." to "इस ट्रेन के बिना रुके स्टेशनों के नाम उपलब्ध नहीं।",
        "Departed from" to "यहाँ से छूटी", "to" to "तक", "just now" to "अभी", "min ago" to "मिनट पहले",
        "Reached destination" to "गंतव्य पर पहुँच गई", "Yet to start from source" to "अभी शुरुआती स्टेशन से नहीं चली", "Arrived at" to "पहुँची",
        "Late by" to "देरी", "Next Stop" to "अगला स्टॉप", "Next stop" to "अगला स्टॉप", "To Reach" to "पहुँचना है", "Delayed by" to "देरी",
        "Open this train number" to "यह ट्रेन नंबर खोलें", "Berth layout" to "बर्थ लेआउट",
        "Coach position may not be accurate for some trains. Please check at the station." to "कुछ ट्रेनों में कोच की स्थिति गलत हो सकती है। स्टेशन पर एक बार जाँच लें।",
        "Free whole journey" to "पूरी यात्रा खाली", "Free part of the way" to "कुछ हिस्सा खाली",
        "No berth layout for this coach (unreserved, luggage or engine)." to "इस कोच का बर्थ लेआउट नहीं है (जनरल, सामान या इंजन)।",
        "LOWER" to "लोअर", "MIDDLE" to "मिडिल", "UPPER" to "अपर", "S.LOWER" to "साइड लोअर", "S.UPPER" to "साइड अपर", "WINDOW" to "खिड़की", "AISLE" to "गलियारा",
        "By class" to "श्रेणी अनुसार", "Most free" to "सबसे ज़्यादा खाली", "Train order" to "ट्रेन क्रम", "Side middle" to "साइड मिडिल",
        "Window" to "खिड़की", "Aisle" to "गलियारा",
        "Running now" to "अभी चल रही", "Started" to "शुरू", "Probably here (estimated, not yet reported)" to "शायद यहाँ है (अनुमान, अभी रिपोर्ट नहीं)",
        "NTES report just now" to "NTES रिपोर्ट अभी", "NTES report" to "NTES रिपोर्ट", "min old" to "मिनट पुरानी", "position estimated" to "स्थिति अनुमानित",
        "Probably at" to "शायद यहाँ", "Checked" to "जाँचा", "Last NTES report" to "आख़िरी NTES रिपोर्ट",
        "mins early" to "मिनट पहले", "AT PLATFORM" to "प्लेटफ़ॉर्म पर", "STARTS HERE" to "यहाँ से शुरू", "ENDS HERE" to "यहाँ समाप्त",
        "CHART_INFO" to "चार्ट 1 ट्रेन के पहले स्टेशन से छूटने के लगभग 4 घंटे पहले बनता है। चार्ट 2 प्रस्थान से लगभग 30 मिनट पहले, करंट बुकिंग और कैंसिलेशन के बाद बनता है। रास्ते के बड़े स्टेशन अपना चार्ट बनाते हैं, इसलिए हर चार्ट स्टेशन पर खाली सीटें बदल सकती हैं।",
        "Journey options" to "यात्रा विकल्प", "Overview" to "सारांश", "Paths" to "रास्ते", "All Seats" to "सभी सीटें", "History" to "इतिहास",
        "About charts" to "चार्ट के बारे में", "not yet" to "अभी नहीं", "checked" to "जाँचा", "Could not load" to "लोड नहीं हुआ",
        "YOUR JOURNEY" to "आपकी यात्रा", "berths free the whole way" to "बर्थ पूरे रास्ते खाली", "free for part of the way" to "रास्ते के कुछ हिस्से में खाली",
        "See" to "देखें", "journey paths" to "यात्रा रास्ते", "By class" to "श्रेणी अनुसार", "Your journey, per class. Tap one to see its seats." to "आपकी यात्रा, हर श्रेणी में। सीटें देखने के लिए टैप करें।",
        "your class" to "आपकी श्रेणी", "whole" to "पूरा", "part" to "आंशिक", "Free part way" to "आंशिक खाली",
        "Coach map" to "कोच नक्शा", "Berths free on your journey, by coach. Tap a coach." to "हर कोच में आपकी यात्रा के लिए खाली बर्थ। कोच पर टैप करें।",
        "Most room" to "सबसे ज़्यादा जगह", "Big number: free the whole way. +N: free part of the way. Thick green border: has whole-way berths." to "बड़ी संख्या: पूरे रास्ते खाली। +N: आंशिक खाली। मोटा हरा बॉर्डर: पूरे रास्ते वाली बर्थ है।",
        "Free berths, leg by leg" to "हर हिस्से में खाली बर्थ", "tightest" to "सबसे कम", "berths free" to "बर्थ खाली", "Plenty (30+)" to "भरपूर (30+)", "Some" to "कुछ", "None" to "कोई नहीं",
        "How free it stays" to "रास्ते में कितनी खाली", "Berths free on each leg of your journey" to "आपकी यात्रा के हर हिस्से में खाली बर्थ", "Max" to "अधिकतम", "Tightest" to "सबसे तंग", "free" to "खाली",
        "Direct journey" to "सीधी यात्रा", "Seat hopping path" to "सीट बदलकर यात्रा", "Partial path" to "आंशिक रास्ता", "One seat for entire journey" to "पूरी यात्रा के लिए एक सीट",
        "seats to complete journey" to "सीटों में पूरी यात्रा", "of the journey with a seat" to "यात्रा सीट के साथ", "Best" to "सबसे अच्छा", "change" to "बदलाव", "changes" to "बदलाव",
        "Verified against chart" to "चार्ट से जाँचा", "Other class: ask TTE" to "दूसरी श्रेणी: TTE से पूछें", "Switch seat at" to "यहाँ सीट बदलें", "Destination reached" to "गंतव्य पहुँचे",
        "Saved to Trips → My routes" to "यात्राएँ → मेरे रास्ते में सहेजा गया", "Save as my route" to "मेरे रास्ते में सहेजें", "stays free after your stop" to "आपके स्टेशन के बाद भी खाली",
        "More seats for this segment" to "इस हिस्से के लिए और सीटें", "Hide" to "छिपाएँ", "See all" to "सभी देखें",
        "No vacant berth on this stretch. Stay on your own ticket or ask the TTE." to "इस हिस्से में कोई खाली बर्थ नहीं। अपने टिकट पर रहें या TTE से पूछें।",
        "Coaches are listed by class, not by their real position in the train. Check coach position at the station." to "कोच श्रेणी के क्रम में हैं, ट्रेन में असली स्थिति नहीं। स्टेशन पर कोच की स्थिति जाँचें।",
        "All classes" to "सभी श्रेणियाँ", "Total" to "कुल", "Whole way" to "पूरा रास्ता", "Partial" to "आंशिक", "Vacant" to "खाली", "Booked" to "बुक", "Unknown" to "अज्ञात",
        "Tap a coach above for its full chart, including booked berths." to "बुक बर्थ सहित पूरा चार्ट देखने के लिए ऊपर कोच पर टैप करें।", "No berths match this filter." to "इस फ़िल्टर में कोई बर्थ नहीं।",
        "more. Use the filters to narrow down." to "और। फ़िल्टर से छाँटें।", "berths in full coach chart" to "बर्थ पूरे कोच चार्ट में", "Loading full coach chart…" to "पूरा कोच चार्ट लोड हो रहा है…",
        "Showing vacant berths only (full chart not loaded)" to "केवल खाली बर्थ (पूरा चार्ट लोड नहीं)", "Layout" to "लेआउट", "List" to "सूची", "Cabin" to "केबिन",
        "Route coverage" to "रास्ता कवरेज", "Seat segment not received for your stretch" to "आपके हिस्से का सीट डेटा नहीं मिला", "Booked on your whole stretch" to "आपके पूरे हिस्से में बुक", "Free" to "खाली",
        "On your trip" to "आपकी यात्रा में", "on your stretch" to "आपके हिस्से में", "No change" to "कोई बदलाव नहीं",
        "Free whole way" to "पूरे रास्ते खाली", "Partly free" to "आंशिक खाली", "On your journey" to "आपकी यात्रा में", "Booked or not in chart" to "बुक या चार्ट में नहीं", "No data" to "डेटा नहीं",
        "Free stretches in this chart" to "इस चार्ट में खाली हिस्से", "Open the coach in All Seats to load the full coach chart with booked segments and quotas." to "बुक हिस्से और कोटा के साथ पूरा कोच चार्ट देखने के लिए 'सभी सीटें' में कोच खोलें।",
        "Coach layout" to "कोच लेआउट", "Seat" to "सीट", "The TTE allots vacant berths. Show this to the TTE and ask before sitting." to "खाली बर्थ TTE देता है। बैठने से पहले TTE को दिखाएँ और पूछें।",
        "My routes" to "मेरे रास्ते", "Tap \"Save as my route\" on a journey path to keep it here." to "किसी रास्ते पर 'मेरे रास्ते में सहेजें' दबाएँ, वह यहाँ दिखेगा।",
        "Alarms & alerts" to "अलार्म और सूचनाएँ", "Edit station alarm" to "स्टेशन अलार्म बदलें", "New station alarm" to "नया स्टेशन अलार्म",
        "We wake you before your station, even if the phone is locked." to "फ़ोन लॉक हो तब भी हम आपके स्टेशन से पहले जगाएँगे।",
        "Choose train" to "ट्रेन चुनें", "Run" to "यात्रा तिथि", "Where" to "कहाँ", "Scheduled arrival" to "निर्धारित आगमन", "Loading stations…" to "स्टेशन लोड हो रहे हैं…",
        "Alarm station" to "अलार्म स्टेशन", "By time" to "समय से", "By GPS" to "GPS से",
        "Uses NTES expected arrival. Works anywhere, even if you are not on the train." to "NTES के संभावित आगमन से। कहीं से भी काम करता है, भले आप ट्रेन में न हों।",
        "Uses your phone's location. Works only if you are inside the train. Most accurate." to "फ़ोन की लोकेशन से। केवल ट्रेन के अंदर होने पर काम करता है। सबसे सटीक।",
        "When" to "कब", "minutes before" to "मिनट पहले", "before the station" to "स्टेशन से पहले", "Update alarm" to "अलार्म अपडेट करें", "Set destination alarm" to "गंतव्य अलार्म लगाएँ",
        "Upcoming alarms" to "आने वाले अलार्म", "No upcoming alarms. Set one above or from a train's live status." to "कोई अलार्म नहीं। ऊपर से या ट्रेन की लाइव स्थिति से लगाएँ।",
        "Finished or turned off" to "पूरे या बंद", "Chart alerts" to "चार्ट सूचनाएँ", "Get a notification when the reservation chart is ready." to "आरक्षण चार्ट बनते ही सूचना पाएँ।",
        "Search vacant seats for a train first; it appears here." to "पहले किसी ट्रेन की खाली सीटें खोजें; वह यहाँ दिखेगी।", "chart ready, notified" to "चार्ट बना, सूचना दी",
        "Warning" to "चेतावनी", "GPS alarm works only if you are inside the train. Keep location on. The NTES time check also stays active as a backup." to "GPS अलार्म केवल ट्रेन के अंदर होने पर काम करता है। लोकेशन चालू रखें। बैकअप के लिए NTES समय जाँच भी चालू रहेगी।",
        "Cancel" to "रद्द करें", "Rang" to "बज चुका", "Off" to "बंद", "Watching" to "नज़र रख रहा", "Show" to "देखें", "Edit" to "बदलें", "Delete" to "हटाएँ", "Delete alarm?" to "अलार्म हटाएँ?",
        "Make alarms reliable" to "अलार्म भरोसेमंद बनाएँ", "Phone settings that can stop an alarm from ringing." to "फ़ोन की सेटिंग जो अलार्म बजने से रोक सकती हैं।",
        "Notifications allowed" to "सूचनाओं की अनुमति", "Show alarm over lock screen" to "लॉक स्क्रीन पर अलार्म दिखाएँ", "Not stopped by battery saver" to "बैटरी सेवर न रोके",
        "Test alarm" to "अलार्म जाँचें", "Check again" to "फिर जाँचें", "Fix" to "ठीक करें", "arr" to "आगमन", "already passed" to "निकल चुकी",
        "Station alarm is on" to "स्टेशन अलार्म चालू है", "No active alarms" to "कोई सक्रिय अलार्म नहीं", "to go" to "बाकी", "Stop" to "बंद करें", "Snooze 5 min" to "5 मिनट बाद",
        "This is how your station alarm will sound." to "आपका स्टेशन अलार्म ऐसे बजेगा।", "snoozed alarm" to "दोबारा अलार्म",
        "Map" to "नक्शा", "Alarms" to "अलार्म", "Train map" to "ट्रेन नक्शा", "Live train map" to "लाइव ट्रेन नक्शा", "Trains near" to "पास की ट्रेनें", "My trains" to "मेरी ट्रेनें",
        "Normal" to "सामान्य", "Satellite" to "सैटेलाइट", "Near station" to "स्टेशन के पास", "Railway lines" to "रेल लाइनें", "Zoom in" to "ज़ूम इन", "Zoom out" to "ज़ूम आउट",
        "My location" to "मेरी लोकेशन", "Show all trains" to "सभी ट्रेनें दिखाएँ", "trains on map" to "ट्रेनें नक्शे पर", "could not be placed" to "नक्शे पर नहीं आ सकीं",
        "Positions are estimated from NTES reports" to "स्थिति NTES रिपोर्ट से अनुमानित", "Center" to "बीच में", "Turn on location" to "लोकेशन चालू करें",
        "No new report for a while. The train may be stopped between stations, for example to let a faster train pass." to "काफ़ी देर से नई रिपोर्ट नहीं। ट्रेन शायद स्टेशनों के बीच रुकी है, जैसे तेज़ ट्रेन को रास्ता देने के लिए।",
        "No trains yet. Search a train's live status, or pick a station to see trains near it." to "अभी कोई ट्रेन नहीं। किसी ट्रेन की लाइव स्थिति खोजें, या पास की ट्रेनें देखने के लिए स्टेशन चुनें।",
        "No running trains found near this station." to "इस स्टेशन के पास कोई चलती ट्रेन नहीं मिली।", "Could not place any train. NTES may be busy; try Refresh." to "कोई ट्रेन नक्शे पर नहीं आ सकी। NTES व्यस्त हो सकता है; रीफ़्रेश करें।",
        "Station alarms, chart alerts, alarm test" to "स्टेशन अलार्म, चार्ट सूचना, अलार्म जाँच",
        "All trains" to "सभी ट्रेनें", "Favourites" to "पसंदीदा", "Mine" to "मेरी", "Rail lines" to "रेल लाइनें", "Go to station" to "स्टेशन पर जाएँ",
        "min late" to "मिनट देर", "Favourite" to "पसंदीदा", "Add to favourites" to "पसंदीदा में जोड़ें",
        "Positions are estimated from NTES reports and move every 20 s; data refreshes every 2 min." to "स्थिति NTES रिपोर्ट से अनुमानित है, हर 20 सेकंड चलती है; डेटा हर 2 मिनट में ताज़ा होता है।",
        "Zoom in on a region to load the trains there." to "उस इलाके की ट्रेनें देखने के लिए ज़ूम इन करें।", "No running trains found here yet. Try zooming or Refresh." to "यहाँ अभी कोई चलती ट्रेन नहीं मिली। ज़ूम करें या रीफ़्रेश करें।",
        "I'm on this train: use my GPS" to "मैं इसी ट्रेन में हूँ: मेरा GPS इस्तेमाल करें", "Shows the train at your real location instead of the last NTES report." to "आख़िरी NTES रिपोर्ट की जगह ट्रेन को आपकी असली लोकेशन पर दिखाता है।",
        "Waiting for a GPS fix…" to "GPS सिग्नल का इंतज़ार…", "You are" to "आप", "away from this train's route, so NTES data is used." to "इस ट्रेन के रूट से दूर हैं, इसलिए NTES डेटा इस्तेमाल हो रहा है।",
        "Train position now follows your GPS." to "ट्रेन की स्थिति अब आपके GPS से चल रही है।", "Position from your phone's GPS" to "स्थिति आपके फ़ोन के GPS से",
        "You are here (GPS)" to "आप यहाँ हैं (GPS)", "At" to "पर",
        "Route to destination" to "गंतव्य तक का रास्ता", "stops left" to "स्टॉप बाकी", "km left" to "km बाकी", "Destination" to "गंतव्य",
        "Tap a stop on the map for its time" to "समय देखने के लिए नक्शे पर स्टॉप टैप करें", "Passed" to "निकल चुकी",
        "Probably passed (estimated)" to "शायद निकल चुकी (अनुमान)", "Probably passed" to "शायद निकल चुकी", "Run history (past days)" to "पिछले दिनों का रन इतिहास",
        "Day before yesterday" to "परसों (बीता)", "When did the train start from" to "ट्रेन कब चली थी", "its first station" to "पहले स्टेशन", "Choose from calendar" to "कैलेंडर से चुनें",
        "Run history" to "रन इतिहास", "delay at each stop, last 7 days" to "हर स्टॉप पर देरी, पिछले 7 दिन", "NTES has no past runs for this train." to "NTES में इस ट्रेन के पिछले रन नहीं हैं।",
        "Reached" to "पहुँची", "Not started" to "नहीं चली", "Open timeline" to "टाइमलाइन खोलें", "Avg" to "औसत",
        "Finding vacant seats…" to "खाली सीटें खोज रहे हैं…", "Fetching train schedule" to "ट्रेन का समय ला रहे हैं", "Fetching train composition" to "कोच की जानकारी ला रहे हैं",
        "Analyzing coaches" to "कोच जाँच रहे हैं", "Checking second chart" to "दूसरा चार्ट जाँच रहे हैं", "Computing journey paths" to "यात्रा रास्ते बना रहे हैं", "classes" to "श्रेणियाँ",
        "COACHES" to "कोच", "Vacant berths per coach" to "हर कोच में खाली बर्थ", "vacant berth segments so far" to "खाली बर्थ हिस्से अब तक", "Starting…" to "शुरू कर रहे हैं…",
        "Not loaded after 3 tries" to "3 बार कोशिश के बाद भी लोड नहीं", "Retry these" to "इन्हें फिर लोड करें",
        "Train cancelled" to "ट्रेन रद्द", "Partly cancelled" to "आंशिक रद्द", "Train diverted" to "ट्रेन का मार्ग बदला", "Train rescheduled" to "ट्रेन का समय बदला",
        "Schedule changed" to "समय-सारणी बदली", "Running normally" to "सामान्य रूप से चल रही", "new special trains" to "नई स्पेशल ट्रेनें",
        "Source: NTES exceptional train info. Checked" to "स्रोत: NTES अपवाद सूचना। जाँचा", "Special trains" to "स्पेशल ट्रेनें", "running or announced" to "चल रही या घोषित",
        "Kumbh / Mela" to "कुंभ / मेला", "Exam special" to "परीक्षा स्पेशल", "Festival special" to "त्योहार स्पेशल", "Holiday / Summer" to "छुट्टी / गर्मी", "Special" to "स्पेशल", "NEW" to "नई",
        "Train numbers starting with 0 and names with SPL are special trains. The list refreshes every day; new ones are marked NEW." to "0 से शुरू होने वाले नंबर और SPL नाम वाली ट्रेनें स्पेशल हैं। सूची हर दिन ताज़ा होती है; नई ट्रेनें NEW से चिह्नित हैं।",
        "Vacant seats on all trains" to "सभी ट्रेनों में खाली सीटें", "Between two stations, after chart preparation" to "दो स्टेशनों के बीच, चार्ट बनने के बाद",
        "Departure from your boarding station" to "आपके स्टेशन से प्रस्थान", "Any time" to "कभी भी", "Early (0–6)" to "सुबह जल्दी (0–6)", "Morning (6–12)" to "सुबह (6–12)",
        "Afternoon (12–17)" to "दोपहर (12–17)", "Evening (17–21)" to "शाम (17–21)", "Night (21–24)" to "रात (21–24)", "Class" to "श्रेणी", "selected" to "चुनी",
        "Tick the trains to check, or check all." to "जाँचने के लिए ट्रेनें चुनें, या सभी।", "Check vacant seats" to "खाली सीटें जाँचें", "Not checked" to "जाँची नहीं",
        "No full-route berth" to "पूरे रास्ते की बर्थ नहीं", "Chart not prepared" to "चार्ट नहीं बना", "Failed" to "विफल", "Cancelled" to "रद्द", "Try" to "आज़माएँ",
        "Tap to open the full chart and journey paths" to "पूरा चार्ट और रास्ते देखने के लिए टैप करें", "Seats on all trains" to "सभी ट्रेनों में सीट", "Ask AI" to "AI से पूछें",
        "Vacant seats on all these trains" to "इन सभी ट्रेनों में खाली सीटें", "Search all trains between two stations" to "दो स्टेशनों के बीच सभी ट्रेनें खोजें",
        "Ask Livechart" to "Livechart से पूछें", "Offline AI ready" to "ऑफ़लाइन AI तैयार", "Quick answers · AI not downloaded" to "तुरंत जवाब · AI डाउनलोड नहीं",
        "Offline AI (Qwen2.5 0.5B)" to "ऑफ़लाइन AI (Qwen2.5 0.5B)", "Runs fully on your phone. Your chart never leaves the device." to "पूरी तरह फ़ोन पर चलता है। आपका चार्ट फ़ोन से बाहर नहीं जाता।",
        "Downloading" to "डाउनलोड हो रहा", "paused (waiting for network)" to "रुका (नेटवर्क का इंतज़ार)", "Download AI model" to "AI मॉडल डाउनलोड करें", "Download AI model?" to "AI मॉडल डाउनलोड करें?",
        "Download" to "डाउनलोड", "Last download failed. Try again." to "पिछला डाउनलोड विफल। फिर कोशिश करें।", "Send" to "भेजें", "Quick answer" to "तुरंत जवाब", "On-device AI" to "फ़ोन पर AI",
        "Ask about seats, coaches, charts…" to "सीट, कोच, चार्ट के बारे में पूछें…", "Ask about this chart, or tap a quick question." to "इस चार्ट के बारे में पूछें, या कोई सवाल टैप करें।",
        "Which seat is best for me?" to "मेरे लिए सबसे अच्छी सीट कौन सी?", "Will I need to change seats?" to "क्या सीट बदलनी पड़ेगी?", "Which coach has the most room?" to "किस कोच में सबसे ज़्यादा जगह?",
        "Where does the train get full?" to "ट्रेन कहाँ भरती है?", "Explain chart 1 and chart 2" to "चार्ट 1 और चार्ट 2 समझाएँ", "What do berth codes mean?" to "बर्थ कोड का मतलब?", "Can I take a vacant berth?" to "क्या मैं खाली बर्थ ले सकता हूँ?",
        "Track on Home Screen" to "होम स्क्रीन पर ट्रैक करें", "Widget auto-updates the live location" to "विजेट लाइव लोकेशन अपने-आप अपडेट करता है", "Add" to "जोड़ें", "Add to home screen" to "होम स्क्रीन पर जोड़ें",
        "AI_HELP" to "इसका जवाब AI मॉडल दे सकता है। ऊपर दाईं ओर AI सेटिंग खोलें और अपनी API key जोड़ें या ऑफ़लाइन मॉडल डाउनलोड करें। उनके बिना भी मैं: दो स्टेशनों के बीच ट्रेनें खोज सकता हूँ (\"Orai to Bhopal\"), ट्रेन की लाइव स्थिति बता सकता हूँ (\"Where is 12801?\"), और आपका चार्ट समझा सकता हूँ।",
        "AI_INTRO" to "हिंदी या अंग्रेज़ी में पूछें। उदाहरण:\n• Orai to Bhopal — ट्रेनें दिखाकर केवल उन्हीं में खाली सीट जाँचता है जिनका चार्ट बन चुका है\n• Where is 12801?\n• मेरे लिए सबसे अच्छी सीट कौन सी? (आपके खोजे चार्ट से)\nSeats में जो भी खोजते हैं वह सहायक को मिलता है।",
        "Thinking" to "सोच रहा हूँ", "From app data" to "ऐप के डेटा से", "Grounded in your searches" to "आपकी खोज पर आधारित", "last chart" to "पिछला चार्ट", "all-trains search" to "सभी ट्रेनों की खोज",
        "Uses" to "इस्तेमाल", "Station pairs and train numbers are looked up live." to "स्टेशन और ट्रेन नंबर लाइव देखे जाते हैं।",
        "No searches yet. Ask \"Orai to Bhopal\" or a train number, or search seats first." to "अभी कोई खोज नहीं। \"Orai to Bhopal\" या ट्रेन नंबर पूछें, या पहले सीट खोजें।",
        "What the AI knows" to "AI को क्या पता है", "AI settings" to "AI सेटिंग", "Forget searches" to "खोज भूल जाएँ", "No answer. Try asking differently." to "जवाब नहीं मिला। दूसरे तरीके से पूछें।",
        "Quick answers still work." to "तुरंत जवाब अब भी काम करते हैं।", "Error" to "त्रुटि", "Which AI answers free questions" to "खुले सवालों का जवाब कौन सा AI दे",
        "Automatic (API key, else offline model, else app answers)" to "अपने-आप (API key, नहीं तो ऑफ़लाइन मॉडल, नहीं तो ऐप)", "My API key (best answers, needs internet)" to "मेरी API key (सबसे अच्छे जवाब, इंटरनेट चाहिए)",
        "Offline model on this phone" to "इस फ़ोन पर ऑफ़लाइन मॉडल", "App answers only (no AI)" to "केवल ऐप के जवाब (AI नहीं)", "API key" to "API key",
        "Your question and your search results are sent to the provider you choose. The key is stored encrypted on this phone." to "आपका सवाल और खोज के नतीजे आपके चुने प्रदाता को भेजे जाते हैं। key इस फ़ोन पर एन्क्रिप्ट होकर रहती है।",
        "Model" to "मॉडल", "API address (OpenAI-compatible)" to "API पता (OpenAI-संगत)", "Get a key" to "key पाएँ", "Save and use" to "सहेजें और इस्तेमाल करें", "Remove key" to "key हटाएँ",
        "Offline model" to "ऑफ़लाइन मॉडल", "Qwen2.5 0.5B installed (about 550 MB)" to "Qwen2.5 0.5B इंस्टॉल (लगभग 550 MB)",
        "The offline model is small, so it is used only to explain your results in words; seat numbers and trains always come from the app." to "ऑफ़लाइन मॉडल छोटा है, इसलिए केवल नतीजे शब्दों में समझाता है; सीट और ट्रेनें हमेशा ऐप से आती हैं।",
        "Check vacant seats on these trains" to "इन ट्रेनों में खाली सीटें जाँचें", "Open live status" to "लाइव स्थिति खोलें", "Find vacant seats in this train" to "इस ट्रेन में खाली सीटें खोजें",
        "Orai to Bhopal" to "Orai to Bhopal", "Where is 12801?" to "12801 कहाँ है?",
        "Chart ready · can be checked now" to "चार्ट तैयार · अभी जाँच सकते हैं", "Chart not prepared yet" to "चार्ट अभी नहीं बना", "Chart time unknown" to "चार्ट समय अज्ञात",
        "Already left your station" to "आपके स्टेशन से निकल चुकी", "Working out chart times…" to "चार्ट का समय निकाल रहे हैं…", "All ready" to "सभी तैयार", "None" to "कोई नहीं",
        "Trains with a ready chart are ticked. Charts come out about 10 h before the train leaves its first station (morning trains: around 8 PM the night before)." to "जिन ट्रेनों का चार्ट तैयार है वे चुनी गई हैं। चार्ट पहले स्टेशन से छूटने के लगभग 10 घंटे पहले बनता है (सुबह की ट्रेनें: पिछली रात लगभग 8 बजे)।",
        "Reading every coach's chart" to "हर कोच का चार्ट पढ़ रहे हैं", "Checking vacancy lists" to "खाली बर्थ सूची जाँच रहे हैं", "coaches" to "कोच",
        "berths free on your stretch so far" to "आपके रास्ते पर अब तक खाली बर्थ", "Free berths on your stretch" to "आपके रास्ते पर खाली बर्थ",
        "Verified against the second chart, made about 30 minutes before departure." to "दूसरे चार्ट से जाँचा गया, जो प्रस्थान से लगभग 30 मिनट पहले बनता है।",
        "Second chart is not prepared yet (usually about 30 minutes before departure). These results are from the first chart; berths can still change." to "दूसरा चार्ट अभी नहीं बना (आमतौर पर प्रस्थान से 30 मिनट पहले)। ये नतीजे पहले चार्ट के हैं; बर्थ बदल सकती हैं।",
        "You chose the first chart. The second chart is newer; switch to it for the latest berths." to "आपने पहला चार्ट चुना। दूसरा चार्ट नया है; ताज़ा बर्थ के लिए उसे चुनें।",
        "Charted at" to "चार्ट स्टेशन", "coach charts read" to "कोच चार्ट पढ़े", "class lists only" to "केवल श्रेणी सूची",
        "Full coach charts always show the latest chart, so only IRCTC's class lists are used for the older chart." to "पूरे कोच चार्ट हमेशा नया चार्ट दिखाते हैं, इसलिए पुराने चार्ट के लिए केवल श्रेणी सूची इस्तेमाल होती है।",
        "Coaches" to "कोच", "All coaches" to "सभी कोच", "This is not the real coach position. Check the coach position at the station." to "यह असली कोच स्थिति नहीं है। स्टेशन पर कोच की स्थिति जाँचें।",
        "Vacant only" to "केवल खाली", "Free for all or part of" to "पूरे या कुछ हिस्से में खाली", "VACANT SEATS" to "खाली सीटें", "ALL SEATS" to "सभी सीटें",
        "No vacant berth on your stretch in this selection." to "इस चुनाव में आपके रास्ते पर कोई खाली बर्थ नहीं।",
        "Full coach charts did not load, so booked berths are not known. Tap Retry above." to "पूरे कोच चार्ट लोड नहीं हुए, इसलिए बुक बर्थ पता नहीं। ऊपर फिर कोशिश करें।",
        "ROUTE COVERAGE" to "रास्ता कवरेज", "TTE quota: held for the TTE to allot on the train. Ask the TTE for it." to "TTE कोटा: ट्रेन में TTE के देने के लिए रखी बर्थ। TTE से माँगें।",
        "Chart history" to "चार्ट इतिहास", "Does not run on this date" to "इस तारीख को नहीं चलती", "Runs" to "चलती है", "not on this date" to "इस तारीख को नहीं",
        "Not on this day" to "इस दिन नहीं", "Day after" to "परसों", "Find vacant seats on these trains" to "इन ट्रेनों में खाली सीटें खोजें", "of" to "में से", "trains run on this day" to "ट्रेनें इस दिन चलती हैं",
        "Vacant berths after the chart, live trains, PNR" to "चार्ट के बाद खाली बर्थ, लाइव ट्रेन, PNR", "Train, route, station or PNR" to "ट्रेन, रास्ता, स्टेशन या PNR",
        "Find a seat for your journey" to "अपनी यात्रा के लिए सीट खोजें", "Checks every train between two stations whose chart is out" to "दो स्टेशनों के बीच हर उस ट्रेन को जाँचता है जिसका चार्ट बन चुका है",
        "Only show trains" to "केवल ट्रेनें दिखाएँ", "One train's seats" to "एक ट्रेन की सीटें", "Check PNR" to "PNR जाँचें", "Booking and current status" to "बुकिंग और वर्तमान स्थिति",
        "All trains with a ready chart" to "जिन ट्रेनों का चार्ट तैयार है", "Live status of" to "लाइव स्थिति", "Trains in the next 8 hours" to "अगले 8 घंटे की ट्रेनें", "Live" to "लाइव",
        "Try: 12801 · Orai to Bhopal tomorrow · Prayagraj · a 10-digit PNR" to "आज़माएँ: 12801 · Orai to Bhopal tomorrow · Prayagraj · 10 अंकों का PNR",
        "Currently at" to "अभी यहाँ", "ETA" to "पहुँच", "covered" to "तय", "left" to "बाकी",
        "Hi! I can look up real railway data for you." to "नमस्ते! मैं आपके लिए असली रेलवे डेटा देख सकता हूँ।", "TIMETABLE" to "समय-सारणी",
        "Clear chat" to "चैट साफ़ करें", "Read aloud" to "पढ़कर सुनाएँ", "Copy" to "कॉपी", "Speak" to "बोलें", "Type or speak your question" to "सवाल लिखें या बोलें",
        "Say a route or a train number" to "रास्ता या ट्रेन नंबर बोलें", "Voice input is not available on this phone." to "इस फ़ोन पर आवाज़ से लिखना उपलब्ध नहीं।",
        "Chats and memory stay on this phone" to "चैट और याद इसी फ़ोन पर रहती है", "Chats stay on this phone; questions go to" to "चैट इसी फ़ोन पर; सवाल भेजे जाते हैं",
        "Tomorrow?" to "कल?", "Check vacant seats" to "खाली सीटें जाँचें", "App answers" to "ऐप के जवाब", "From NTES timetable" to "NTES समय-सारणी से",
        "From NTES live status" to "NTES लाइव स्थिति से", "From your chart" to "आपके चार्ट से", "Kanpur to Gwalior" to "Kanpur to Gwalior", "Kanpur to Gwalior tomorrow" to "Kanpur to Gwalior kal",
    )
}
