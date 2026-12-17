package app.remi

import java.time.*
import java.time.temporal.TemporalAdjusters

enum class IntentType { NOTE, TASK, LIST, FIND, TODAY, SNOOZE, DONE, CLARIFY }
data class Command(val type: IntentType, val text: String = "", val at: Long = 0,
    val repeatDays: Int = 0, val priority: Int = 1, val category: Int = 8,
    val day: String = "", val evening: Boolean = false, val question: String = "")

object Commands {
    private val values = listOf(
        "ноль zero","один одна одну one","два две two","три three","четыре four","пять five",
        "шесть six","семь seven","восемь eight","девять nine","десять ten","одиннадцать eleven",
        "двенадцать twelve","тринадцать thirteen","четырнадцать fourteen","пятнадцать fifteen",
        "шестнадцать sixteen","семнадцать seventeen","восемнадцать eighteen","девятнадцать nineteen",
        "двадцать twenty","тридцать thirty","сорок forty","пятьдесят fifty"
    ).flatMapIndexed { i, words -> words.split(" ").map { it to if(i < 21) i else 20+(i-20)*10 } }.toMap()
    private val number = Regex("\\b(" + values.keys.joinToString("|") + ")\\b")
    private fun numbers(s:String) = Regex("""\b(20|30|40|50) ([1-9])\b""").replace(
        number.replace(s) { values.getValue(it.value).toString() }
    ) { (it.groupValues[1].toInt()+it.groupValues[2].toInt()).toString() }
    private val weekdays = listOf("понедельник|monday","вторник|tuesday","сред[ау]|wednesday",
        "четверг|thursday","пятниц[ау]|friday","суббот[ау]|saturday","воскресенье|sunday")
    private val weekday = Regex("""\b(?:(?:в|on) )?(?:(?:следующ(?:ий|ую|ее)|кажд(?:ый|ую|ое)|next|every) )?("""+
        weekdays.joinToString("|")+""")\b""")
    private val date = Regex("""\b(послезавтра|завтра|сегодня|the day after tomorrow|tomorrow|today)\b""")
    private val period = Regex("""\b(?:this |in the )?(утром|утра|вечером|вечера|ночи|дня|morning|evening|am|pm)\b""")
    private val time = Regex("""(?:\b(?:в|к|at) |(?=\b\d{1,2}:\d\d\b))(\d{1,2})(?:[:. ](\d{2}))?(?: час(?:а|ов)?)?\b""")
    private val delay = Regex("""\b(?:через|на|in|for)\s+(?:(\d{1,5}|an?|полтора)\s+)?(минут[уы]?|мин|час(?:а|ов)?|день|дня|дней|minutes?|hours?|days?)\b""")
    private val remind = Regex("""\b(?:напомни(?:ть|м)?(?: мне)?|поставь (?:таймер|напоминание)|remind me(?: to)?|set a timer)\b""")
    private val prefix = Regex("""^(?:пожалуйста |please )?(?:запиши|запомни|сохрани|добавь|note|remember|write down|save)(?: мне)?(?: заметку| a note)?\b[ :,-]*""")
    private val categories = listOf("важн|important","работ|заказ|станок|проект|work|order|project","мам|семь[яе]|личн|mom|family",
        "купить|магазин|покуп|buy|shopping","иде[ияю]|мысль|idea","учеб|лекци|диплом|экзамен|study|exam",
        "оплат|банк|счет|рубл|деньги|pay|finance|bank","встреч|созвон|meeting")
    fun classify(s:String) = categories.indexOfFirst { Regex(it).containsMatchIn(s.lowercase().replace('ё','е')) }.let { if(it<0) 8 else it }
    fun clarify(original:String,answer:String):String {
        val reply=answer.trim().lowercase()
        if(reply.isEmpty()) return original
        if(remind.containsMatchIn(reply)) return reply
        val normalized=numbers(original.lowercase())
        if(Regex("""^(утром|утра|вечером|вечера|am|pm|in the morning|in the evening)$""").matches(reply)){
            if(time.containsMatchIn(normalized)) return normalized+" "+reply
        }
        if(time.containsMatchIn(numbers(reply)) || delay.containsMatchIn(numbers(reply))){
            var body=time.replace(period.replace(normalized," "), " ")
            if(date.containsMatchIn(reply)||weekday.containsMatchIn(reply)||delay.containsMatchIn(numbers(reply))) {
                body=date.replace(weekday.replace(body," "), " ")
            }
            return (body+" "+reply).replace(Regex("""\s+""")," ").trim()
        }
        return original+" "+reply
    }
    fun parse(input:String, now:ZonedDateTime = ZonedDateTime.now(), en:Boolean=false):Command {
        fun ask(ru:String, english:String) = Command(IntentType.CLARIFY, input, question=if(en) english else ru)
        val raw=input.trim().trimEnd('.', '?', '!').replace(Regex("""^(?:эй[, ]+(?:р[еэ]ми|риме)|hey[, ]+rem[iy])[,! ]*""",RegexOption.IGNORE_CASE),"")
        val src=raw.lowercase().replace('ё','е').replace(Regex("""[,;!]\s*""")," ").trim()
        if(src.isBlank()) return ask("Что записать?","What should I save?")
        if(Regex("""^(я (?:уже )?сделал[а]?|готово|выполнено|done|i did it|mark as done)$""").matches(src)) return Command(IntentType.DONE)
        if(Regex("""^(какие .*дела|что (?:у меня |мне )?сегодня|планы на сегодня|today.s tasks|what.*today)""").containsMatchIn(src))
            return Command(IntentType.TODAY)
        if(Regex("""^(найди|покажи|что я запис|find|search|what did i (?:write|save))""").containsMatchIn(src)) {
            val yesterday=src.contains("вчера") || src.contains("yesterday")
            return Command(IntentType.FIND,src.replace(Regex("""^(?:найди|покажи|что я запис\p{L}*|find|search|what did i (?:write|save))(?: заметк[уи]| (?:a )?notes?)?(?: про| about| for)?\s*"""),"")
                .replace(Regex("""\b(вчера|yesterday|сегодня|today|вечером|evening)\b"""),"").trim(),
                day=when { yesterday -> now.minusDays(1).toLocalDate().toString()
                    "сегодня" in src || "today" in src -> now.toLocalDate().toString()
                    else -> "" },evening="вечером" in src || "evening" in src)
        }
        val p = when { Regex("срочн|urgent").containsMatchIn(src) -> 3
            Regex("важн|important").containsMatchIn(src) -> 2
            else -> 1 }
        val cat=classify(src)
        if(prefix.containsMatchIn(src) && !remind.containsMatchIn(src)) {
            val body=raw.drop(prefix.find(src)!!.value.length).trim().trimStart(':',',',' ').trim()
            return if(body.isBlank()) ask("Что записать?","What should I save?") else Command(IntentType.NOTE,body,priority=p,category=cat)
        }
        val s=numbers(src).replace("через полчаса","через 30 минут").replace("in half an hour","in 30 minutes")
        val rel=delay.find(s)
        val snooze=Regex("^(отложи|перенеси|snooze|postpone)").containsMatchIn(s)
        val wd=weekday.find(s)
        val dt=date.find(s)
        val tm=time.find(s)
        val ampm=period.find(s)?.value.orEmpty()
        val daily=Regex("""\b(каждый день|daily|every day)\b""")
        val scheduled=remind.containsMatchIn(s)||snooze||rel!=null||wd!=null||dt!=null||tm!=null||daily.containsMatchIn(s)
        if(!scheduled) {
            if(Regex("^(напомни|поставь напоминание|remind|set a reminder)").containsMatchIn(src))
                return ask("Уточни, когда и о чём напомнить","When and what should I remind you about?")
            if(Regex("^(купить|купи|список покупок|buy|shopping list)\\b").containsMatchIn(src)) {
                val items=raw.substringAfter(" ", "").replace(Regex("^покупок:? |^list:? "),"")
                    .split(Regex("""\s*(?:,|;|\bи\b|\band\b)\s*""")).filter { it.isNotBlank() }
                return if(items.isEmpty()) ask("Что купить?","What should I buy?") else Command(IntentType.LIST,items.joinToString("\n"),category=3)
            }
            if(Regex("""^(задача |нужно |надо |task |todo )""").containsMatchIn(s)) return Command(IntentType.TASK,raw.substringAfter(' '),priority=p,category=cat)
            return Command(IntentType.NOTE,raw,priority=p,category=cat)
        }
        val query=ask("Уточни время, например «завтра в 08:00»","Please specify a time, like tomorrow at 08:00")
        if(delay.findAll(s).count()>1 || time.findAll(s).count()>1 || (rel!=null && (tm!=null||wd!=null||dt!=null)) ||
            date.findAll(s).count()>1 || (wd!=null && dt!=null)) return query
        val repeat=when { wd!=null && Regex("кажд|every").containsMatchIn(wd.value) -> 7
            daily.containsMatchIn(s) -> 1
            else -> 0 }
        val target = when {
            rel!=null -> {
                val amount=rel.groupValues[1]
                val unit=rel.groupValues[2]
                if(amount=="полтора" && unit!="часа") return query
                if(amount.isEmpty() && unit !in listOf("час","минуту","день","hour","minute","day")) return query
                val count=amount.toLongOrNull() ?: 1L
                if(count<=0 || count>10000) return query
                when {
                    amount=="полтора" && unit=="часа" -> now.plusMinutes(90)
                    unit.startsWith("час")||unit.startsWith("hour") -> now.plusHours(count)
                    unit.startsWith("д")||unit.startsWith("day") -> now.plusDays(count)
                    else -> now.plusMinutes(count)
                }
            }
            tm!=null -> {
                var h=tm.groupValues[1].toInt()
                val m=tm.groupValues[2].toIntOrNull() ?: 0
                if(h>23 || m>59) return query
                if(h in 1..12 && tm.groupValues[1].length<2 && tm.groupValues[2].isBlank() && ampm.isBlank()) return query
                if(ampm.isNotBlank()) {
                    if(h>12) return query
                    h=h%12 + if(Regex("вечер|pm|evening|дня").containsMatchIn(ampm)) 12 else 0
                }
                var day=now.toLocalDate().plusDays(when (dt?.value) {
                    "послезавтра","the day after tomorrow" -> 2L
                    "завтра","tomorrow" -> 1L
                    else -> 0L
                })
                if(wd!=null) {
                    val dow=DayOfWeek.of(1+weekdays.indexOfFirst { Regex(it).matches(wd.groupValues[1]) })
                    day=day.with(if(repeat>0) TemporalAdjusters.nextOrSame(dow) else TemporalAdjusters.next(dow))
                }
                var at=day.atTime(h,m).atZone(now.zone)
                if(at<=now && repeat>0) at=at.plusDays(repeat.toLong())
                if(at<=now) return ask("Это время уже прошло. На когда перенести?","This time is in the past. When instead?")
                at
            }
            else -> return query
        }
        val instant=target.toInstant().toEpochMilli()
        if(snooze) return Command(IntentType.SNOOZE,at=instant)
        var body=s
        listOf(delay,weekday,date,daily,time,period,remind).forEach { body=it.replace(body," ") }
        body=body.replace(Regex("\\s+")," ").trim(' ',':',',','-').removePrefix("to ").removePrefix("про ")
        if(body.isBlank()) return ask("О чём напомнить?","What should I remind you about?")
        if(Regex("""\b(через|минут\p{L}*|час\p{L}*|hours?|minutes?)\b""").containsMatchIn(body)) return query
        return Command(IntentType.TASK,body,instant,repeat,p,cat)
    }
}
fun Long.local():ZonedDateTime=Instant.ofEpochMilli(this).atZone(ZoneId.systemDefault())
fun nextOccurrence(anchor:Long, days:Int, after:Long):Long {
    require(days>0)
    var next=anchor.local().plusDays(days.toLong())
    while(next.toInstant().toEpochMilli()<=after) next=next.plusDays(days.toLong())
    return next.toInstant().toEpochMilli()
}
