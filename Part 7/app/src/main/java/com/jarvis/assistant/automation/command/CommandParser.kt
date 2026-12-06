package com.jarvis.assistant.automation.command

import com.jarvis.assistant.automation.phone.DomainNormalizer
import com.jarvis.assistant.automation.phone.SystemSettingsDestination
import java.text.Normalizer
import java.util.Locale

data class ParsedCommandResult(
    val command: JarvisCommand?,
    val confidence: Float,
    val matchedPattern: String = ""
)

object CommandParser {

    private const val CONFIDENCE_THRESHOLD = 0.90f

    // Only exact Devanagari utterances for local device controls. Route to the existing
    // handlers so permission checks and adjustment amounts are identical to English.
    private val HINDI_LOCAL_ALIASES = mapOf(
        "टॉर्च चालू करो" to "turn on flashlight",
        "टॉर्च जलाओ" to "turn on flashlight",
        "टॉर्च बंद करो" to "turn off flashlight",
        "टॉर्च बुझाओ" to "turn off flashlight",
        "आवाज़ बढ़ाओ" to "volume up",
        "आवाज बढ़ाओ" to "volume up",
        "आवाज़ कम करो" to "volume down",
        "आवाज कम करो" to "volume down",
        "आवाज़ बंद करो" to "mute",
        "आवाज बंद करो" to "mute",
        "स्क्रीन की चमक बढ़ाओ" to "brightness up",
        "स्क्रीन की चमक कम करो" to "brightness down",
    ).mapKeys { (phrase, _) -> Normalizer.normalize(phrase, Normalizer.Form.NFC) }
    private val HINDI_SPACES = Regex("[\\s\\p{Zs}]+")
    private val HINDI_ASSISTANT_PREFIX = Regex("^(?:जार्विस|हे जार्विस)(?:[,，] *| +)")

    private fun hindiLocalAlias(input: String): String? {
        if (input.length > 120 || input.none { it in '\u0900'..'\u097F' }) return null
        val phrase = HINDI_SPACES.replace(Normalizer.normalize(input, Normalizer.Form.NFC), " ")
            .trim()
            .trimEnd('।', '॥')
            .trimEnd()
            .replaceFirst(HINDI_ASSISTANT_PREFIX, "")
        return HINDI_LOCAL_ALIASES[phrase]
    }

    // Words/queries that are too vague to safely act on without checking with the user first.
    // If speech recognition only picks up one of these (or something this short), it usually
    // means the mic missed the real title, not that the user actually wants to play "it".
    private val AMBIGUOUS_PLAY_WORDS = setOf(
        "something", "anything", "whatever", "that", "this", "it", "one",
        "song", "video", "music", "gana", "gane", "track",
        "kuch", "kuch bhi", "pata nahi", "i don't know", "idk", "um", "uh", "hmm", "huh"
    )

    /**
     * Returns true when a parsed YouTube play query is too vague/short to trust blindly
     * (likely a mis-heard or dropped title), meaning Jarvis should confirm with the user
     * before actually launching a video instead of guessing.
     */
    fun isAmbiguousPlayQuery(query: String): Boolean {
        val q = query.trim().lowercase(Locale.ROOT)
        if (q.isBlank()) return true
        if (q.length < 3) return true
        if (AMBIGUOUS_PLAY_WORDS.contains(q)) return true
        val words = q.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (words.isEmpty()) return true
        if (words.size == 1 && words[0].length <= 3) return true
        if (words.all { AMBIGUOUS_PLAY_WORDS.contains(it) }) return true
        return false
    }

    fun parse(input: String, isAwaitingConfirmation: Boolean = false, isAwaitingDisambiguation: Boolean = false): ParsedCommandResult {
        val recognized = input
            .replace(Regex("(?i)^(hey jarvis|hi jarvis|hello jarvis|ok jarvis|jarvis|service)[,\\s]*"), "")
            .replace(Regex("[.,!?:;\"'\\s]+$"), "")
            .trim()
            .lowercase(Locale.ROOT)

        val clean = if (!isAwaitingConfirmation && !isAwaitingDisambiguation) {
            hindiLocalAlias(recognized) ?: recognized
        } else recognized

        if (clean.isBlank()) {
            return ParsedCommandResult(null, 0.0f)
        }

        // Mobile utility intents: explicit, anchored patterns only.
        // The SMS composer always requires a manual Send tap in the SMS app.
        val alarmMatch = Regex("^(?:set\\s+)?alarm\\s+(?:for\\s+|at\\s+)?(\\d{1,2})(?::(\\d{2}))?\\s*(am|pm)?(?:\\s+(?:lagao|laga\\s+do|set\\s+karo))?$").matchEntire(clean)
        if (alarmMatch != null) {
            var hour = alarmMatch.groupValues[1].toInt()
            val minute = alarmMatch.groupValues[2].toIntOrNull() ?: 0
            val meridiem = alarmMatch.groupValues[3]
            if (meridiem.isNotEmpty() && hour in 1..12) {
                hour = (hour % 12) + if (meridiem == "pm") 12 else 0
            }
            if (hour in 0..23 && minute in 0..59) {
                return ParsedCommandResult(JarvisCommand.SetAlarm(hour, minute), 0.98f, "SET_ALARM")
            }
        }
        val timerMatch = Regex("^(?:set\\s+)?(?:a\\s+)?timer\\s+(?:for\\s+)?(\\d{1,4})\\s*(seconds?|minutes?|hours?)(?:\\s+(?:lagao|set\\s+karo))?$").matchEntire(clean)
        if (timerMatch != null) {
            val amount = timerMatch.groupValues[1].toInt()
            val unit = timerMatch.groupValues[2]
            val seconds = amount * when {
                unit.startsWith("hour") -> 3600
                unit.startsWith("minute") -> 60
                else -> 1
            }
            if (seconds in 1..86400) {
                return ParsedCommandResult(JarvisCommand.SetTimer(seconds), 0.98f, "SET_TIMER")
            }
        }
        val smsMatch = Regex("^(?:compose|draft|write)\\s+(?:an?\\s+)?sms\\s+(?:to\\s+)?(\\+?[0-9][0-9 ()-]{5,24})\\s+(?:saying|message|text)\\s+(.+)$").matchEntire(clean)
        if (smsMatch != null) {
            return ParsedCommandResult(
                JarvisCommand.ComposeSms(smsMatch.groupValues[1].trim(), smsMatch.groupValues[2].trim()),
                0.98f, "COMPOSE_SMS"
            )
        }

        // 1. Confirmations & Cancellations (Priority when awaiting confirmation)
        if (isAwaitingConfirmation) {
            if (clean.matches(Regex("^(yes|yeah|yup|send|send it|confirm|do it|sure|okay|go ahead|please send|haan|haanji|kardo|theek hai|avunu|sare|chey|aamaa|sari|ho|thik ache|thik ahe|kar da|kar do).*"))) {
                return ParsedCommandResult(JarvisCommand.ConfirmAction(true), 1.0f, "CONFIRM")
            }
            if (clean.matches(Regex("^(no|nope|cancel|don't|dont|never mind|stop|abort|nahi|mat karo|ruko|vaddu|oddu|vendaam|nako|thamba|naahi|mat kara).*"))) {
                return ParsedCommandResult(JarvisCommand.ConfirmAction(false), 1.0f, "CANCEL")
            }
        }

        // 2. Disambiguation choice when multiple contacts match
        if (isAwaitingDisambiguation) {
            return ParsedCommandResult(JarvisCommand.DisambiguationChoice(clean), 0.95f, "DISAMBIGUATION")
        }

        // 2b. Instant Stop / Pause / Kill-Switch
        if (clean.matches(Regex("^(?:hey\\s+jarvis\\s+|ok\\s+jarvis\\s+)?(ruko|ruk\\s+jao|bas|bas\\s+karo|stop|wait|pause|hold\\s+on|thamba|aagu|nako)$"))) {
            return ParsedCommandResult(JarvisCommand.StopOrPause, 1.0f, "STOP_OR_PAUSE")
        }

        val prefix = "^(?:please\\s+|can you\\s+|could you\\s+|just\\s+|ek\\s+kaam\\s+karo\\s+)?"

        // 2c. Safe Screen Scroll Gestures (Hinglish natural phrasing)
        // Note: Users say "screen upar lo" / "upar karo" to move content up to reveal lower items (= Scroll Down)
        if (clean.matches(Regex("$prefix(?:screen\\s+)?(?:upar\\s+lo|upar\\s+karo|upar\\s+kijiye|scroll\\s+down|down\\s+karo|neeche\\s+scroll|scroll\\s+karo|aur\\s+dikhao|aur\\s+neeche|thoda\\s+down(?:\\s+karo)?|thoda\\s+scroll(?:\\s+karo)?|swip\\s+karo|swipe\\s+karo)(?:\\s+screen)?$")) ||
            clean.matches(Regex("^scroll\\s+karo\\s+screen(?:\\s+ko)?$")) ||
            clean.matches(Regex("^screen\\s+ko\\s+upar\\s+lo$"))
        ) {
            return ParsedCommandResult(JarvisCommand.ScrollScreen("down", "medium"), 0.98f, "SCROLL_DOWN")
        }

        if (clean.matches(Regex("$prefix(?:screen\\s+)?(?:neeche\\s+lo|neeche\\s+karo|scroll\\s+up|upar\\s+scroll|wapas\\s+upar|upar\\s+dikhao|thoda\\s+upar)(?:\\s+screen)?$")) ||
            clean.matches(Regex("^screen\\s+ko\\s+neeche\\s+lo$"))
        ) {
            return ParsedCommandResult(JarvisCommand.ScrollScreen("up", "medium"), 0.98f, "SCROLL_UP")
        }

        // 2d. Explicit Navigation Guards (Strictly isolated from generic fallbacks)
        if (clean.matches(Regex("$prefix(?:go\\s+back|back|back\\s+karo|peeche\\s+jao|peeche\\s+lo|wapas\\s+jao|wapas\\s+aao|again\\s+swipe\\s+kar\\s+back\\s+karo)$"))) {
            return ParsedCommandResult(JarvisCommand.NavigateBack, 0.98f, "NAVIGATE_BACK")
        }
        if (clean.matches(Regex("$prefix(?:go\\s+home|home\\s+screen|home\\s+jao|home\\s+chalo|home\\s+pe\\s+aao)$"))) {
            return ParsedCommandResult(JarvisCommand.NavigateHome, 0.98f, "NAVIGATE_HOME")
        }

        // 2c-1. UI Click Element by Text (e.g. "click submit", "tap cart", "login pe click karo")
        val clickRegex = Regex("$prefix(?:click|tap|press)\\s+(?:on\\s+)?(.+)$", RegexOption.IGNORE_CASE)
        val clickHinglish = Regex("^(.+?)\\s+pe\\s+(?:click|tap|press)\\s*(?:karo|kardo|kijiye)?$", RegexOption.IGNORE_CASE)
        val clickMatch = clickRegex.find(clean) ?: clickHinglish.find(clean)
        if (clickMatch != null && !clean.contains("photo") && !clean.contains("picture") && !clean.contains("selfie")) {
            val target = clickMatch.groupValues[1].trim()
            val nonTargets = setOf("here", "screen", "button", "karo", "kardo", "it")
            if (target.isNotBlank() && target.length >= 2 && target !in nonTargets) {
                return ParsedCommandResult(JarvisCommand.ClickElementByText(target), 0.96f, "CLICK_ELEMENT_BY_TEXT")
            }
        }

        // 2d-1. Multi-Action Voice Protocols (Tony Stark Mode)
        if (clean.contains("coding protocol") || clean.contains("business protocol") ||
            clean.contains("wholesale mode") || clean.contains("lockdown protocol") || clean.contains("unlock protocol")) {
            return ParsedCommandResult(JarvisCommand.ExecuteProtocol(clean), 0.99f, "EXECUTE_PROTOCOL")
        }

        // 2d-2. Proactive Status Report / Briefing
        if (clean.matches(Regex("$prefix(?:status\\s+report|morning\\s+briefing|briefing\\s+do|report\\s+batao|kya\\s+haal\\s+hai|system\\s+status)$"))) {
            return ParsedCommandResult(JarvisCommand.ProactiveStatusReport, 0.98f, "STATUS_REPORT")
        }

        // 2d-3. Zero-Touch WhatsApp Reader & Silent Reply
        if (clean.matches(Regex("$prefix(?:unread\\s+messages?(?:\\s+batao)?|kiska\\s+message\\s+aaya\\s+hai|whatsapp\\s+messages?(?:\\s+batao)?)$"))) {
            return ParsedCommandResult(JarvisCommand.ReadUnreadWhatsApp, 0.98f, "READ_UNREAD_WHATSAPP")
        }
        val waReplyRegex = Regex("$prefix(.+?)\\s+ko\\s+reply\\s+(?:bhejo|karo|do)\\s+(.+)$")
        val waReplyMatch = waReplyRegex.find(clean)
        if (waReplyMatch != null) {
            val contact = waReplyMatch.groupValues[1].trim()
            val msg = waReplyMatch.groupValues[2].trim()
            return ParsedCommandResult(JarvisCommand.SendSilentWhatsAppReply(contact, msg), 0.98f, "SILENT_WHATSAPP_REPLY")
        }

        // 2d-4. Tactical Screen Scanner
        if (clean.matches(Regex("$prefix(?:scan\\s+this\\s+screen|is\\s+page\\s+ko\\s+analyze\\s+karo|compare\\s+prices(?:\\s+on\\s+screen)?|screen\\s+scan\\s+karo|page\\s+analyze\\s+karo)$"))) {
            return ParsedCommandResult(JarvisCommand.ScanScreenTactical, 0.98f, "TACTICAL_SCANNER")
        }

        // 2d-5. Drop My Needle / PC Bridge
        if (clean.matches(Regex("$prefix(?:send\\s+(?:this\\s+)?to\\s+(?:my\\s+)?pc|yeh\\s+link\\s+(?:save|share)\\s+karo|share\\s+to\\s+pc)$"))) {
            return ParsedCommandResult(JarvisCommand.ShareToPC("PC"), 0.98f, "SHARE_TO_PC")
        }

        // 2d-6. Recall Core Memory Query
        if (clean.startsWith("recall ") || clean.contains("maine kaunsa") || clean.contains("maine kaunsi")) {
            return ParsedCommandResult(JarvisCommand.RecallFact(clean), 0.98f, "RECALL_FACT")
        }

        // 2d-7. Optical Camera Vision Diagnosis & Bill Totaling
        if (clean.matches(Regex("$prefix(?:camera\\s+(?:se\\s+)?(?:dekho|scan\\s+karo|analyze\\s+karo)|scan\\s+(?:this\\s+)?bill|is\\s+bill\\s+ko\\s+scan\\s+karo|yeh\\s+kya\\s+hai|look\\s+at\\s+this|take\\s+a\\s+look|diagnose\\s+this)$"))) {
            return ParsedCommandResult(JarvisCommand.CameraVisionScan(), 0.98f, "CAMERA_VISION_SCAN")
        }

        // 2d-8. Security Guard Biometric / Passphrase Authorization
        if (clean.startsWith("authorize nazib") || clean.startsWith("authorization nazib") ||
            clean.matches(Regex("$prefix(?:authorize\\s+me|security\\s+authorization|enter\\s+security\\s+pin)\\s*(.+)?$"))) {
            return ParsedCommandResult(JarvisCommand.SecurityAuthorize(clean), 0.99f, "SECURITY_AUTHORIZE")
        }

        // 2d-9. Expense & Order Ledger Query ("Jarvis, aaj ka hisab batao")
        if (clean.matches(Regex("$prefix(?:aaj\\s+ka\\s+hisa+b(?:\\s+batao)?|kharcha\\s+batao|today's\\s+expenses?|total\\s+expenses?(?:\\s+today)?|aaj\\s+kitna\\s+kharcha\\s+hua|ledger\\s+summary)$"))) {
            return ParsedCommandResult(JarvisCommand.QueryExpenseLedger, 0.98f, "QUERY_EXPENSE_LEDGER")
        }

        // 2d-10. Smart Call Screening Quick-Reject Action
        if (clean.matches(Regex("$prefix(?:busy\\s+hoon\\s+message\\s+(?:daal\\s+do|bhej\\s+do|karo)|reject\\s+call(?:\\s+and\\s+send\\s+message)?|call\\s+reject\\s+karo|cut\\s+the\\s+call)$"))) {
            return ParsedCommandResult(JarvisCommand.CallScreeningAction("REJECT_WITH_SMS"), 0.98f, "CALL_SCREENING_REJECT")
        }

        // 2e. Contextual E-Commerce & Product Search (Flipkart / Google / Web)
        val ecomRegex = Regex("$prefix(?:(?:open\\s+karo|kholo|jao|me\\s+jao|pe\\s+dekho|search\\s+karo|dekho)\\s+)?(flipkart|google|amazon)(?:\\s+(?:pe|me|mein|par))?\\s*(?:na\\s+)?(.+)$")
        val ecomMatch = ecomRegex.find(clean)
        if (ecomMatch != null) {
            val platform = ecomMatch.groupValues[1]
            val rawQuery = ecomMatch.groupValues[2].trim()
            if (rawQuery.isNotBlank() && !rawQuery.matches(Regex("^(open|chalu|chalao|kholo)$"))) {
                val resolved = com.jarvis.assistant.data.memory.ConversationContextMemory.resolveContextualQuery(rawQuery)
                return ParsedCommandResult(JarvisCommand.ContextualSearch(resolved, platform), 0.96f, "CONTEXTUAL_SEARCH")
            }
        }

        // 2f. Conversational Modifiers (e.g. "Yeh wala nahi, ice cream wala", "500 liter wala")
        if (clean.matches(Regex(".*(?:yeh\\s+wala\\s+nahi|ye\\s+nahi|wala\\s+chahiye|wala\\s+dekho|500\\s+liter|ice\\s+cream).*")) &&
            com.jarvis.assistant.data.memory.ConversationContextMemory.hasContext()
        ) {
            val resolved = com.jarvis.assistant.data.memory.ConversationContextMemory.resolveContextualQuery(clean)
            return ParsedCommandResult(JarvisCommand.ContextualSearch(resolved, com.jarvis.assistant.data.memory.ConversationContextMemory.targetPlatform), 0.94f, "CONTEXTUAL_FOLLOWUP")
        }

        // 3. Flashlight / Torch Commands (Strict Anchoring & Natural Variations across Indian languages)
        val flashWords = "(?:flash\\s*light|flash\\s*lite|flashlight|flash|torch|light|batti)"
        if (clean.matches(Regex("$prefix(?:turn\\s+on|open|enable|switch\\s+on)\\s+(?:the\\s+)?$flashWords$")) ||
            clean.matches(Regex("$prefix(?:turn|switch)\\s+(?:the\\s+)?$flashWords\\s+on$")) ||
            clean.matches(Regex("$prefix$flashWords\\s+(?:on|chalu|jalao|chalu\\s+karo|chalu\\s+kar\\s+do|on\\s+karo|on\\s+chey|on\\s+pannu|jwalao|chalu\\s+kara|jara)$")) ||
            clean.matches(Regex("$prefix(?:turn\\s+torch\\s+on|turn\\s+$flashWords\\s+on)$"))
        ) {
            return ParsedCommandResult(JarvisCommand.Flash(true), 0.98f, "FLASH_ON")
        }
        if (clean.matches(Regex("$prefix(?:turn\\s+off|close|disable|switch\\s+off)\\s+(?:the\\s+)?$flashWords$")) ||
            clean.matches(Regex("$prefix(?:turn|switch)\\s+(?:the\\s+)?$flashWords\\s+off$")) ||
            clean.matches(Regex("$prefix$flashWords\\s+(?:off|band|bujhao|band\\s+karo|band\\s+kar\\s+do|off\\s+karo|off\\s+chey|off\\s+pannu|nibhao|band\\s+kara|buta)$")) ||
            clean.matches(Regex("$prefix(?:turn\\s+torch\\s+off|turn\\s+$flashWords\\s+off)$"))
        ) {
            return ParsedCommandResult(JarvisCommand.Flash(false), 0.98f, "FLASH_OFF")
        }

        // 3b. YouTube Subscribe (Strict Anchoring)
        if (clean.matches(Regex("$prefix(?:subscribe|hit\\s+subscribe|click\\s+subscribe|press\\s+subscribe|subscribe\\s+to\\s+(?:this|the)\\s+channel|subscribe\\s+(?:karo|kardo|kar\\s+do))$"))) {
            return ParsedCommandResult(JarvisCommand.SubscribeChannel, 0.97f, "YOUTUBE_SUBSCRIBE")
        }

        // 3c. YouTube Fullscreen Toggle (Strict Anchoring)
        if (clean.matches(Regex("$prefix(?:make\\s+it\\s+|go\\s+)?full\\s*screen(?:\\s+mode)?$")) ||
            clean.matches(Regex("$prefix(?:make|go)\\s+full\\s*screen$")) ||
            clean.matches(Regex("$prefix(?:expand|maximi[sz]e)\\s+(?:the\\s+)?(?:video|screen|player)$")) ||
            clean.matches(Regex("^full\\s*screen\\s+(?:karo|kardo|kar\\s+do)$"))
        ) {
            return ParsedCommandResult(JarvisCommand.ToggleFullscreen, 0.97f, "YOUTUBE_FULLSCREEN")
        }

        // 4. Brightness Controls (Strict Anchoring)
        val levelWords = "(\\d{1,3}|zero|mute|min|minimum|lowest|silence|nil|off|ten|twenty|twenty five|quarter|thirty|forty|fifty|half|sixty|seventy|seventy five|eighty|ninety|hundred|full|max|maximum|highest)"
        val brightnessPattern = Regex("$prefix(?:set|make|turn|put|bring)?\\s*(?:the\\s+)?(?:screen\\s+)?brightness\\s*(?:to|at|is|=)?\\s*$levelWords\\s*%?$")
            .find(clean)
            ?: Regex("^(?:screen\\s+)?brightness\\s+(?:ko\\s+)?$levelWords\\s*(?:percent|%|karo)?$").find(clean)
            ?: Regex("$prefix(?:make|set)\\s+(?:the\\s+)?(?:screen\\s+)?brightness\\s+$levelWords$").find(clean)

        if (brightnessPattern != null) {
            val token = brightnessPattern.groupValues[1]
            val level = parseNumericLevel(token)
            if (level != null) {
                return ParsedCommandResult(JarvisCommand.Brightness(level), 0.96f, "BRIGHTNESS_SET")
            }
        }

        if (clean == "increase brightness" || clean == "brightness up" ||
            clean == "make it brighter" || clean == "make screen brighter" ||
            clean == "turn up brightness" || clean == "raise brightness" ||
            clean == "brighter" || clean == "more brightness" ||
            clean == "bright up" || clean == "screen brighter" ||
            clean == "brightness badhao" || clean == "light badhao" ||
            clean == "brightness badha do" || clean == "light badha do") {
            return ParsedCommandResult(JarvisCommand.Brightness(0, isRelative = true, delta = 20), 0.95f, "BRIGHTNESS_UP")
        }
        if (clean == "decrease brightness" || clean == "brightness down" ||
            clean == "dim brightness" || clean == "lower brightness" ||
            clean == "make it dimmer" || clean == "make screen dimmer" ||
            clean == "turn down brightness" || clean == "reduce brightness" ||
            clean == "dim the screen" || clean == "dimmer" ||
            clean == "less brightness" || clean == "screen dimmer" ||
            clean == "brightness kam" || clean == "light kam" ||
            clean == "brightness kam karo" || clean == "light kam karo") {
            return ParsedCommandResult(JarvisCommand.Brightness(0, isRelative = true, delta = -20), 0.95f, "BRIGHTNESS_DOWN")
        }
        if (clean == "maximum brightness" || clean == "full brightness" ||
            clean == "brightness maximum" || clean == "brightness full" ||
            clean == "max brightness" || clean == "brightness max" ||
            clean == "brightest") {
            return ParsedCommandResult(JarvisCommand.Brightness(100), 0.95f, "BRIGHTNESS_MAX")
        }
        if (clean == "minimum brightness" || clean == "lowest brightness" ||
            clean == "brightness minimum" || clean == "brightness lowest" ||
            clean == "min brightness" || clean == "brightness min" ||
            clean == "brightness zero" || clean == "dimmest") {
            return ParsedCommandResult(JarvisCommand.Brightness(0), 0.95f, "BRIGHTNESS_MIN")
        }

        // 5. Volume Controls (Strict Anchoring)
        val volumePattern = Regex("$prefix(?:set|make|turn|put|bring)?\\s*(?:the\\s+)?(?:media\\s+|sound\\s+)?volume\\s*(?:to|at|is|=)?\\s*$levelWords\\s*%?$")
            .find(clean)
            ?: Regex("^(?:media\\s+|sound\\s+)?volume\\s+(?:ko\\s+)?$levelWords\\s*(?:percent|%|karo)?$").find(clean)
            ?: Regex("$prefix(?:make|set)\\s+(?:the\\s+)?(?:media\\s+|sound\\s+)?volume\\s+$levelWords$").find(clean)

        if (volumePattern != null) {
            val token = volumePattern.groupValues[1]
            val level = parseNumericLevel(token)
            if (level != null) {
                return ParsedCommandResult(JarvisCommand.Volume(level), 0.96f, "VOLUME_SET")
            }
        }

        if (clean == "volume up" || clean == "increase volume" ||
            clean == "louder" || clean == "turn up volume" ||
            clean == "turn up the volume" || clean == "raise volume" ||
            clean == "raise the volume" || clean == "more volume" ||
            clean == "volume increase" || clean == "increase the volume" ||
            clean == "make it louder" || clean == "up the volume" ||
            clean == "sound up" || clean == "audio up" ||
            clean == "volume badhao" || clean == "awaz badhao" ||
            clean == "volume badha do" || clean == "awaz badha do" ||
            clean == "crank up" || clean == "pump up the volume") {
            return ParsedCommandResult(JarvisCommand.Volume(0, isRelative = true, delta = 1), 0.95f, "VOLUME_UP")
        }
        if (clean == "volume down" || clean == "decrease volume" ||
            clean == "lower volume" || clean == "softer" ||
            clean == "turn down volume" || clean == "turn down the volume" ||
            clean == "reduce volume" || clean == "reduce the volume" ||
            clean == "less volume" || clean == "volume decrease" ||
            clean == "decrease the volume" || clean == "lower the volume" ||
            clean == "make it softer" || clean == "quieter" ||
            clean == "sound down" || clean == "audio down" ||
            clean == "volume kam" || clean == "awaz kam" ||
            clean == "volume kam karo" || clean == "awaz kam karo" ||
            clean == "make it quieter" || clean == "down the volume") {
            return ParsedCommandResult(JarvisCommand.Volume(0, isRelative = true, delta = -1), 0.95f, "VOLUME_DOWN")
        }
        if (clean == "mute" || clean == "mute volume" || clean == "silence media" ||
            clean == "mute the volume" || clean == "mute it" ||
            clean == "go silent" || clean == "silent mode" ||
            clean == "sound band" || clean == "volume band" ||
            clean == "volume zero" || clean == "awaz band") {
            return ParsedCommandResult(JarvisCommand.Volume(0), 0.95f, "VOLUME_MUTE")
        }
        if (clean == "full volume" || clean == "max volume" ||
            clean == "maximum volume" || clean == "volume max" ||
            clean == "volume full" || clean == "awaz full" ||
            clean == "loudest") {
            return ParsedCommandResult(JarvisCommand.Volume(100), 0.95f, "VOLUME_MAX")
        }

        // 6. Media Playback Controls (Strict Anchoring)
        if (clean == "pause" || clean == "pause music" || clean == "pause video" || clean == "pause playback" ||
            clean == "pause the music" || clean == "pause the video" || clean == "stop playing") {
            return ParsedCommandResult(JarvisCommand.PauseMedia, 0.98f, "MEDIA_PAUSE")
        }
        if (clean == "resume" || clean == "resume music" || clean == "resume playback" || clean == "continue playback" ||
            clean == "resume the music" || clean == "continue playing" || clean == "resume playing") {
            return ParsedCommandResult(JarvisCommand.ResumeMedia, 0.98f, "MEDIA_RESUME")
        }
        if (clean == "next" || clean == "next video" || clean == "next song" || clean == "skip" ||
            clean == "skip this" || clean == "next track" || clean == "play next") {
            return ParsedCommandResult(JarvisCommand.NextMedia, 0.98f, "MEDIA_NEXT")
        }
        if (clean == "previous" || clean == "previous video" || clean == "previous song" ||
            clean == "go back" || clean == "previous track" || clean == "play previous") {
            return ParsedCommandResult(JarvisCommand.PreviousMedia, 0.98f, "MEDIA_PREVIOUS")
        }

        // 7. Memory Commands
        if (clean.startsWith("remember ") || clean.startsWith("remember that ")) {
            val fact = input.replace(Regex("(?i)^(hey jarvis|jarvis|please)?\\s*(remember that|remember)\\s*"), "").trim()
            return ParsedCommandResult(JarvisCommand.Remember(fact), 0.95f, "MEMORY_REMEMBER")
        }
        if (clean.startsWith("forget ") || clean.startsWith("forget that ") || clean.startsWith("forget my ")) {
            val target = input.replace(Regex("(?i)^(hey jarvis|jarvis|please)?\\s*(forget that|forget my|forget about|forget)\\s*"), "").trim()
            return ParsedCommandResult(JarvisCommand.Forget(target), 0.95f, "MEMORY_FORGET")
        }
        if (clean == "what do you remember about me" || clean == "what do you remember" || clean == "tell me what you remember") {
            return ParsedCommandResult(JarvisCommand.WhatDoYouRemember, 0.98f, "MEMORY_WHAT")
        }

        // Memory Recall: Birthday
        if (clean.matches(Regex("$prefix(?:when\\s+is|what\\s+is|when's|what's|tell\\s+me|do\\s+you\\s+know)\\s+(?:my\\s+)?birthday$")) ||
            clean.matches(Regex("$prefix(?:mera\\s+)?(?:birthday|janamdin)\\s+(?:kab\\s+hai|kab\\s+aata\\s+hai|kab\\s+h)$")) ||
            clean == "when is my birthday" || clean == "what is my birthday" || clean == "mera birthday kab hai") {
            return ParsedCommandResult(JarvisCommand.RecallBirthday, 0.98f, "MEMORY_RECALL_BIRTHDAY")
        }

        // Memory Recall: Favorite Song
        if (clean.matches(Regex("$prefix(?:what\\s+is|what's|tell\\s+me|do\\s+you\\s+know)\\s+(?:my\\s+)?favou?rite\\s+(?:song|music|gana|track)$")) ||
            clean.matches(Regex("$prefix(?:mera\\s+)?favou?rite\\s+(?:gana|song)\\s+(?:kaun\\s+sa\\s+hai|kya\\s+hai)$")) ||
            clean == "what is my favorite song" || clean == "what is my favourite song" || clean == "mera favorite gana kaun sa hai") {
            return ParsedCommandResult(JarvisCommand.RecallFavoriteSong, 0.98f, "MEMORY_RECALL_FAVORITE_SONG")
        }

        // Memory Recall: Routine
        if (clean.matches(Regex("$prefix(?:what\\s+is|what's|tell\\s+me|do\\s+you\\s+know)\\s+(?:my\\s+)?(?:daily\\s+)?routine$")) ||
            clean.matches(Regex("$prefix(?:mera\\s+)?(?:daily\\s+)?routine\\s+(?:kya\\s+hai|batao)$")) ||
            clean == "what is my routine" || clean == "what is my daily routine" || clean == "mera routine kya hai") {
            return ParsedCommandResult(JarvisCommand.RecallRoutine, 0.98f, "MEMORY_RECALL_ROUTINE")
        }

        // 8. Calling & Messaging (Strict Intent Filtering)

        // 0. WhatsApp Delete Message ("delete for everyone" must be checked before the
        //    generic "delete message" pattern so intent isn't lost)
        val deleteEveryoneRegex = Regex(
            "${prefix}delete\\s+(?:the\\s+)?(?:last\\s+|my\\s+|that\\s+)?(?:whatsapp\\s+)?message" +
                "(?:\\s+(?:on|from|in)\\s+whatsapp)?\\s*(?:from|for)\\s+everyone" +
                "(?:\\s+(?:to|for|from)\\s+([a-zA-Z0-9\\s]+))?$",
            RegexOption.IGNORE_CASE
        )
        val deleteEveryoneMatch = deleteEveryoneRegex.find(clean)
        if (deleteEveryoneMatch != null) {
            val contact = deleteEveryoneMatch.groupValues.getOrNull(1)?.trim()?.takeIf { it.isNotBlank() }
            return ParsedCommandResult(JarvisCommand.WhatsAppDeleteMessage(contact, forEveryone = true), 0.96f, "WHATSAPP_DELETE_EVERYONE")
        }

        val deleteForMeRegex = Regex(
            "${prefix}delete\\s+(?:the\\s+)?(?:last\\s+|my\\s+|that\\s+)?(?:whatsapp\\s+)?message" +
                "(?:\\s+(?:on|from|in)\\s+whatsapp)?" +
                "(?:\\s+(?:to|for)\\s+([a-zA-Z0-9\\s]+))?$",
            RegexOption.IGNORE_CASE
        )
        val deleteForMeMatch = deleteForMeRegex.find(clean)
        if (deleteForMeMatch != null) {
            val contact = deleteForMeMatch.groupValues.getOrNull(1)?.trim()?.takeIf { it.isNotBlank() }
            return ParsedCommandResult(JarvisCommand.WhatsAppDeleteMessage(contact, forEveryone = false), 0.94f, "WHATSAPP_DELETE_FOR_ME")
        }

        // A. WhatsApp Video Call
        val waVideoRegex = Regex("$prefix(?:whatsapp\\s+video\\s+call\\s+(?:to\\s+)?|video\\s+call\\s+(?:to\\s+)?([a-zA-Z0-9\\s]+?)\\s+on\\s+whatsapp|video\\s+call\\s+(?:to\\s+)?)([a-zA-Z0-9\\s]+?)$", RegexOption.IGNORE_CASE)
        val waVideoHinglish = Regex("^([a-zA-Z0-9]+)\\s+ko\\s+(?:whatsapp\\s+)?video\\s+call\\s*(?:karo|lagao|kardo)$", RegexOption.IGNORE_CASE)
        val waVideoMatch = waVideoRegex.find(clean) ?: waVideoHinglish.find(clean)
        if (waVideoMatch != null && (clean.contains("video") || clean.contains("whatsapp"))) {
            val contact = (waVideoMatch.groupValues.getOrNull(2)?.takeIf { it.isNotBlank() } ?: waVideoMatch.groupValues[1])
                .replace(Regex("(?i)\\s+(on\\s+whatsapp|using\\s+whatsapp|karo|lagao|kardo)$"), "")
                .trim()
            if (contact.isNotBlank() && !listOf("me", "him", "her", "them", "someone", "anyone").contains(contact)) {
                return ParsedCommandResult(JarvisCommand.WhatsAppCall(contact, video = true), 0.96f, "WHATSAPP_VIDEO_CALL")
            }
        }

        // B. WhatsApp Voice Call
        val waVoiceRegex = Regex("$prefix(?:whatsapp\\s+call(?:\\s+to)?|make\\s+a\\s+whatsapp\\s+call\\s+to|call\\s+([a-zA-Z0-9\\s]+?)\\s+on\\s+whatsapp)\\s*([a-zA-Z0-9\\s]*)$", RegexOption.IGNORE_CASE)
        val waVoiceHinglish = Regex("^([a-zA-Z0-9]+)\\s+ko\\s+whatsapp\\s+call\\s*(?:karo|lagao|kardo)$", RegexOption.IGNORE_CASE)
        val waVoiceMatch = waVoiceRegex.find(clean) ?: waVoiceHinglish.find(clean)
        if (waVoiceMatch != null && clean.contains("whatsapp") && !clean.contains("message") && !clean.contains("msg")) {
            val c1 = waVoiceMatch.groupValues.getOrNull(2)?.trim() ?: ""
            val c2 = waVoiceMatch.groupValues.getOrNull(1)?.trim() ?: ""
            val rawContact = if (c1.isNotBlank()) c1 else c2
            val contact = rawContact.replace(Regex("(?i)\\s+(on\\s+whatsapp|using\\s+whatsapp|karo|lagao)$"), "").trim()
            if (contact.isNotBlank() && !listOf("me", "him", "her", "them", "someone").contains(contact)) {
                return ParsedCommandResult(JarvisCommand.WhatsAppCall(contact, video = false), 0.96f, "WHATSAPP_VOICE_CALL")
            }
        }

        // C. WhatsApp Messages (Anchored with clear recipient and message)
        val waComprehensiveRegex = Regex("$prefix(?:send\\s+(?:a\\s+)?(?:whatsapp\\s+)?message\\s+(?:to\\s+)?|send\\s+(?:a\\s+)?whatsapp\\s+(?:to\\s+)?|message\\s+(?:to\\s+)?|whatsapp\\s+(?:to\\s+)?)\\s*([a-zA-Z0-9]+)\\s+(?:that|saying|:)?\\s*(.+)$", RegexOption.IGNORE_CASE)
        val waComprehensiveHinglish = Regex("^([a-zA-Z0-9]+)\\s+ko\\s+(?:whatsapp\\s+)?(?:message|msg)?\\s*(?:bhejo|karo|bhej do)\\s*(?:saying|that|:)?\\s*(.+)$", RegexOption.IGNORE_CASE)
        val waSendMatch = waComprehensiveRegex.find(input) ?: waComprehensiveHinglish.find(input)
        if (waSendMatch != null) {
            val contact = waSendMatch.groupValues[1]
                .replace(Regex("(?i)\\s+(on\\s+whatsapp|via\\s+whatsapp|using\\s+whatsapp)$"), "")
                .trim()
            val message = waSendMatch.groupValues[2].trim()
            val nonContacts = listOf("me", "someone", "anyone", "him", "her", "that", "to", "the", "for")
            if (contact.isNotBlank() && message.isNotBlank() && !nonContacts.contains(contact.lowercase(Locale.ROOT))) {
                return ParsedCommandResult(JarvisCommand.WhatsAppMessage(contact, message), 0.96f, "WHATSAPP_MESSAGE")
            }
        }

        // D. Cellular Phone Call (SIM / Dialer)
        // Must start with call verb (e.g. "call mom", "dial 9876543210", "make a phone call to dad")
        val phoneCallRegex = Regex("$prefix(?:make\\s+(?:a\\s+)?(?:phone\\s+)?call\\s+to|phone\\s+call\\s+to|dial|call(?:\\s+to)?)\\s+([a-zA-Z0-9+\\s]+)$", RegexOption.IGNORE_CASE)
        val phoneCallHinglish = Regex("^([a-zA-Z0-9+\\s]+?)\\s+ko\\s+(?:phone\\s+|call\\s+)?(?:call\\s+karo|call\\s+lagao|phone\\s+karo|phone\\s+lagao)$", RegexOption.IGNORE_CASE)
        val phoneCallMatch = phoneCallRegex.find(clean) ?: phoneCallHinglish.find(clean)
        if (phoneCallMatch != null && !clean.contains("whatsapp") && !clean.contains("video")) {
            val target = phoneCallMatch.groupValues[1].trim()
                .replace(Regex("(?i)^(him|her|them|someone|anyone|later|back)$"), "")
                .trim()
            val nonTargetWords = listOf("it", "that", "this", "day", "off", "back", "later", "yesterday", "tomorrow", "jarvis")
            if (target.isNotBlank() && target.length >= 2 && !nonTargetWords.contains(target.lowercase(Locale.ROOT))) {
                return ParsedCommandResult(JarvisCommand.PhoneCall(target), 0.96f, "PHONE_CALL")
            }
        }

        // 9. YouTube Video Play & Search (Strict Intent Anchoring)
        // Search must never fall through to the autoplay branch.
        val compoundSearch = Regex(
            "$prefix" + "open\\s+youtube\\s+(?:and\\s+|&\\s*)?search(?:\\s+for)?\\s+(.+)$"
        ).matchEntire(clean)?.groupValues?.get(1)?.takeUnless { it == "for" }
            ?: Regex(
                "$prefix" + "youtube\\s+(?:pe|par|mein)\\s+(.+?)\\s+" +
                    "(?:search\\s+(?:karo|kar\\s+do)|dhundo|dhoondo|khojo)$"
            ).matchEntire(clean)?.groupValues?.get(1)
        if (!compoundSearch.isNullOrBlank()) {
            return ParsedCommandResult(JarvisCommand.SearchYouTube(compoundSearch), 0.96f, "YOUTUBE_SEARCH")
        }

        val openAndPlayMatch = Regex(
            "$prefix(?:open\\s+youtube\\s+(?:and|&)?\\s*play\\s+)(.+)$",
            RegexOption.IGNORE_CASE
        ).find(clean)
        if (openAndPlayMatch != null) {
            val query = openAndPlayMatch.groupValues[1].trim()
            if (query.isNotBlank()) {
                return ParsedCommandResult(JarvisCommand.PlayYouTube(query), 0.96f, "YOUTUBE_OPEN_AND_PLAY")
            }
        }

        // Explicit "play on youtube [query]" or "play in youtube [query]"
        val playOnYtMatch = Regex("$prefix(?:play\\s+(?:on|in|from)\\s+youtube\\s+)(.+)$", RegexOption.IGNORE_CASE).find(clean)
        if (playOnYtMatch != null) {
            val q = playOnYtMatch.groupValues[1]
                .replace(Regex("(?i)\\s+(song|video|gana)$"), "")
                .trim()
            if (q.isNotBlank()) {
                return ParsedCommandResult(JarvisCommand.PlayYouTube(q), 0.97f, "YOUTUBE_PLAY_ON")
            }
        }

        // Hinglish Suffix Play: "<query> (song|gana|video)? (play karo|chalao|laga do|chala do|play kardo|bajao)"
        val ytSuffixRegex = Regex("^(.+?)\\s+(?:song|gana|video|track)?\\s*(?:play\\s+karo|play\\s+kardo|chalao|laga\\s+do|chala\\s+do|bajao|baja\\s+do)$", RegexOption.IGNORE_CASE)
        val ytSuffixMatch = ytSuffixRegex.find(clean)
        if (ytSuffixMatch != null && !clean.startsWith("open ") && !clean.startsWith("launch ")) {
            var raw = ytSuffixMatch.groupValues[1].trim()
            raw = raw.replace(Regex("(?i)^(hey jarvis|jarvis|please|in|on|at|pe|par)\\s+"), "")
                .replace(Regex("(?i)^(youtube\\s+(?:pe|par|in|on)?)\\s*"), "")
                .replace(Regex("(?i)\\s+(ke\\s+gane|ka\\s+gana|song|video|gana)$"), "")
                .trim()
            if (raw.isNotBlank() && raw.length > 1 && !listOf("cricket", "match", "game", "football").contains(raw.lowercase(Locale.ROOT))) {
                return ParsedCommandResult(JarvisCommand.PlayYouTube(raw), 0.96f, "YOUTUBE_PLAY_HINGLISH_SUFFIX")
            }
        }

        // Favorite Song Shortcut ("play my favorite song", "mera favorite gana chalao")
        if (clean.matches(Regex("$prefix(?:play\\s+(?:my\\s+)?(?:favou?rite\\s+song|favou?rite|song)|(?:mera\\s+)?favou?rite\\s+(?:gana|song)\\s+(?:play\\s+karo|chalao|bajao|laga\\s+do))$")) ||
            clean == "play something i like" || clean == "play my song") {
            return ParsedCommandResult(JarvisCommand.PlayYouTube("my favorite song"), 0.98f, "YOUTUBE_PLAY_FAVORITE")
        }

        // Standard Play: "Play Believer", "Play Shape of You on YouTube", "youtube pe Believer chalao"
        val ytPlayRegex = Regex("$prefix(?:play|chalao|laga\\s+do|bajao)\\s+(?:a\\s+|the\\s+)?(?:song\\s+|video\\s+)?(.+)$", RegexOption.IGNORE_CASE)
        val ytPlayMatch = ytPlayRegex.find(clean)
        val isCasualSpeech = clean.contains("game") || clean.contains("match") || clean.contains("store") ||
                clean.contains("cricket") || clean.contains("football") || clean.contains("with") ||
                clean.contains("talking") || clean.contains("friend") || clean.contains("cousin") ||
                clean.startsWith("open ") || clean.startsWith("launch ")

        if (ytPlayMatch != null && !isCasualSpeech) {
            var rawQuery = ytPlayMatch.groupValues[1].trim()
                .replace(Regex("[.,!?:;\"'\\s]+$"), "")
            rawQuery = rawQuery
                .replace(Regex("(?i)^(in|on|at)\\s+youtube\\s+"), "")
                .replace(Regex("(?i)\\s+(on|in|pe|par|from|or|and)\\s+youtube$"), "")
                .replace(Regex("(?i)\\s+(song|video|gana|track|again)$"), "")
                .replace(Regex("[.,!?:;\"'\\s]+$"), "")
                .trim()
            if (rawQuery.isNotBlank() && rawQuery.length > 1 && rawQuery != "youtube" && rawQuery != "song" && rawQuery != "music") {
                return ParsedCommandResult(JarvisCommand.PlayYouTube(rawQuery), 0.95f, "YOUTUBE_PLAY")
            }
        }

        // YouTube Search: "search on youtube [query]" or "search [query] on youtube" or "search [query] video"
        val ytSearchPattern1 = Regex("$prefix(?:search\\s+on\\s+youtube|search\\s+in\\s+youtube|search\\s+youtube\\s+for|youtube\\s+pe\\s+search\\s+karo)\\s+(.+)$", RegexOption.IGNORE_CASE).find(clean)
        val ytSearchPattern2 = Regex("$prefix(?:search\\s+for|search)\\s+(.+?)\\s+(?:on|in)\\s+youtube$", RegexOption.IGNORE_CASE).find(clean)
        val ytSearchPattern3 = Regex("^(.+?)\\s+(?:youtube\\s+pe\\s+search\\s+karo|youtube\\s+search\\s+karo)$", RegexOption.IGNORE_CASE).find(clean)
        val ytSearchMatch = ytSearchPattern1 ?: ytSearchPattern2 ?: ytSearchPattern3
        if (ytSearchMatch != null) {
            val query = ytSearchMatch.groupValues[1].trim()
                .replace(Regex("(?i)\\s+(on\\s+youtube|in\\s+youtube|pe|par|search\\s+karo)$"), "")
                .trim()
            if (query.isNotBlank()) {
                return ParsedCommandResult(JarvisCommand.SearchYouTube(query), 0.96f, "YOUTUBE_SEARCH")
            }
        }

        // 10. Multi-Website and Web URL Navigation
        val cleanForDomain = clean
            .replace(Regex("\\s+dot\\s+"), ".")
            .replace(Regex("\\bdot\\s+(com|org|net|in|io|co|ai|edu|gov|app|dev|me)\\b"), ".$1")
            .replace("twenty first", "21st")
            .replace("twenty-first", "21st")

        val hasExplicitOpenVerb = cleanForDomain.startsWith("open ") ||
                cleanForDomain.startsWith("launch ") ||
                cleanForDomain.startsWith("go to ") ||
                cleanForDomain.startsWith("browse ") ||
                cleanForDomain.contains("website") ||
                cleanForDomain.contains("tab") ||
                cleanForDomain.contains("in chrome") ||
                cleanForDomain.contains("in browser")

        // Check for opening multiple websites: "open vercel.com and github.com", "open vercel, github and twitter"
        val multiUrls = DomainNormalizer.extractMultipleUrls(cleanForDomain)
        if (hasExplicitOpenVerb && multiUrls.size > 1) {
            val hasWebIntent = multiUrls.any { url ->
                cleanForDomain.contains(".com") || cleanForDomain.contains(".dev") ||
                cleanForDomain.contains(".org") || cleanForDomain.contains(".net") ||
                cleanForDomain.contains(".in") || cleanForDomain.contains(".io") ||
                cleanForDomain.contains("wersel") || cleanForDomain.contains("vercel") ||
                cleanForDomain.contains("github") || cleanForDomain.contains("chatgpt") ||
                cleanForDomain.contains("21st")
            }
            if (hasWebIntent) {
                return ParsedCommandResult(JarvisCommand.OpenWebUrls(multiUrls), 0.98f, "OPEN_MULTIPLE_URLS")
            }
        }

        // Single Domain / Web URL check (e.g. "open vercel.com", "open wersel.com", "open 21st.dev", "twenty first dot dev")
        val domainRegex = Regex(".*\\b([a-zA-Z0-9-]+\\.(?:com|org|net|in|io|co|ai|edu|gov|app|dev|me)(?:/[^\\s]*)?)\\b.*", RegexOption.IGNORE_CASE)
        val domainMatch = domainRegex.find(cleanForDomain)
        if (domainMatch != null && hasExplicitOpenVerb && !clean.contains("message") && !clean.contains("whatsapp")) {
            val rawDomain = domainMatch.groupValues[1].trim()
            val normalizedUrl = DomainNormalizer.normalizeToUrl(rawDomain)
            return ParsedCommandResult(JarvisCommand.OpenWebUrls(listOf(normalizedUrl)), 0.98f, "WEB_URL")
        }

        // Phonetic Domain / Spoken tech websites: "open wersel", "open varsel", "open vercel", "open 21st dev", "open website vercel", "open flipkart website"
        if (cleanForDomain.startsWith("open ") || cleanForDomain.startsWith("launch ") || cleanForDomain.startsWith("go to ") || cleanForDomain.startsWith("browse ")) {
            val target = cleanForDomain.replace(Regex("(?i)^(open|launch|go to|browse)\\s+(the\\s+)?"), "")
                .replace(Regex("(?i)^(the\\s+)?(website|site|web)\\s+"), "")
                .replace(Regex("(?i)\\s+(website|site|web|in browser|in chrome)$"), "")
                .trim()
            val isExplicitWeb = cleanForDomain.contains("website") || cleanForDomain.contains("site") ||
                    cleanForDomain.contains("in browser") || cleanForDomain.contains("in chrome") ||
                    DomainNormalizer.isKnownWebAlias(target)
            if (isExplicitWeb && target.isNotBlank()) {
                val normalizedUrl = DomainNormalizer.normalizeToUrl(target)
                return ParsedCommandResult(JarvisCommand.OpenWebUrls(listOf(normalizedUrl)), 0.97f, "WEB_KNOWN_ALIAS")
            }
        }

        // Web Search (Google in browser) - Must explicitly have search or google intent
        val searchWebRegex = Regex("$prefix(?:search\\s+on\\s+google|search\\s+the\\s+web\\s+for|search\\s+google\\s+for|search\\s+for|search|google)\\s+(.+?)(?:\\s+(?:on\\s+google|on\\s+the\\s+web|online|in\\s+browser))?$", RegexOption.IGNORE_CASE)
        val searchHinglish = Regex("^(.+?)\\s+(?:search\\s+karo|search\\s+kardo|google\\s+karo|google\\s+pe\\s+search\\s+karo)$", RegexOption.IGNORE_CASE)
        val searchWebMatch = searchWebRegex.find(clean) ?: searchHinglish.find(clean)
        if (searchWebMatch != null && !clean.contains("youtube")) {
            val query = searchWebMatch.groupValues[1]
                .replace(Regex("(?i)\\s*(on google|on the web|on the internet|online|on browser|pe search karo|search karo|please)$"), "")
                .trim()
            // Ignore casual speech like "search me", "search here"
            if (query.isNotBlank() && query.length > 1 && !listOf("me", "here", "it", "this", "that").contains(query.lowercase(Locale.ROOT))) {
                return ParsedCommandResult(JarvisCommand.SearchWeb(query), 0.95f, "WEB_SEARCH")
            }
        }

        // 10b. Go To Background / Standby
        if (clean.matches(Regex("$prefix(?:go\\s+to\\s+background|go\\s+background|go\\s+in\\s+background|go\\s+in\\s+the\\s+background|minimize|go\\s+to\\s+home\\s+screen|go\\s+home|background\\s+me\\s+jao|background\\s+mein\\s+jao|background\\s+ki\\s+vellu|background\\s+po|background\\s+ch\\s+jao|background\\s+la\\s+ja|background\\s+e\\s+jao|send\\s+to\\s+background|go\\s+to\\s+sleep|sleep\\s+jarvis|enter\\s+standby|standby\\s+mode|so\\s+jao|paduko|sleep)$", RegexOption.IGNORE_CASE))) {
            return ParsedCommandResult(JarvisCommand.GoToBackground, 1.0f, "GO_TO_BACKGROUND")
        }

        SystemSettingsDestination.commandTarget(clean)?.let { target ->
            return ParsedCommandResult(JarvisCommand.OpenApp(target), 0.98f, "OPEN_SYSTEM_SETTINGS_PAGE")
        }

        // 11. Open Apps (Strict: Must start with open/launch, not casual words)
        val openAppRegex = Regex("$prefix(?:open|launch)\\s+(?:the\\s+)?([a-zA-Z0-9\\s]+)$", RegexOption.IGNORE_CASE)
        val openMatch = openAppRegex.find(clean)
        if (openMatch != null) {
            var app = openMatch.groupValues[1].trim()
            app = app.replace(Regex("(?i)\\s+(app|application|please|for me|now)$"), "").trim()
            val nonAppWords = listOf("door", "window", "gate", "bottle", "box", "bag", "something", "anything", "background", "tab", "website", "site")
            val isWebDomain = app.contains(".com") || app.contains(".dev") || app.contains(".org") ||
                    app.contains(".net") || app.contains(".io") || DomainNormalizer.isKnownWebAlias(app)
            if (app.isNotBlank() && !nonAppWords.contains(app.lowercase(Locale.ROOT)) && !isWebDomain) {
                return ParsedCommandResult(JarvisCommand.OpenApp(app), 0.95f, "OPEN_APP")
            }
        }

        return ParsedCommandResult(null, 0.0f)
    }

    private fun parseNumericLevel(token: String): Int? {
        val clean = token.lowercase(Locale.ROOT).trim()
        clean.toIntOrNull()?.let { return it.coerceIn(0, 100) }
        return when (clean) {
            "zero", "mute", "min", "minimum", "lowest", "silence", "nil", "off" -> 0
            "ten" -> 10
            "twenty" -> 20
            "twenty five", "quarter" -> 25
            "thirty" -> 30
            "forty" -> 40
            "fifty", "half" -> 50
            "sixty" -> 60
            "seventy" -> 70
            "seventy five" -> 75
            "eighty" -> 80
            "ninety" -> 90
            "hundred", "full", "max", "maximum", "highest" -> 100
            else -> null
        }
    }
}
