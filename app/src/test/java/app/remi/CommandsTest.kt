package app.remi

import java.time.*
import org.junit.Assert.*
import org.junit.Test

class CommandsTest {
    private val now=ZonedDateTime.parse("2026-12-17T10:52:11+03:00[Europe/Moscow]")
    private fun parse(s:String)=Commands.parse(s,now)
    private fun checkTime(s:String,expected:ZonedDateTime){
        val cmd=parse(s)
        assertEquals(s,expected.toInstant().toEpochMilli(),cmd.at)
    }
    @Test fun callMom(){
        val cmd=parse("Эй, Реми! Напомни мне через пятнадцать минут позвонить маме")
        assertEquals(IntentType.TASK,cmd.type)
        assertEquals("позвонить маме",cmd.text)
        assertEquals(900000L,cmd.at-now.toInstant().toEpochMilli())
    }
    @Test fun otherWordOrder()=checkTime("Через 15 минут напомни позвонить",now.plusMinutes(15))
    @Test fun hour()=checkTime("Через час напомни про документы",now.plusHours(1))
    @Test fun spokenCompound()=checkTime("Через двадцать пять минут позвонить",now.plusMinutes(25))
    @Test fun tomorrow()=checkTime("Завтра в восемь утра напомни про документы",now.plusDays(1).withHour(8).withMinute(0).withSecond(0))
    @Test fun evening()=checkTime("Сегодня в семь вечера напомни сходить в магазин",now.withHour(19).withMinute(0).withSecond(0))
    @Test fun afterTomorrow()=checkTime("Послезавтра в 08:15 напомни про документы",now.plusDays(2).withHour(8).withMinute(15).withSecond(0))
    @Test fun nextFriday()=checkTime("В следующую пятницу в 16:00 напомни про отчёт",now.plusDays(1).withHour(16).withMinute(0).withSecond(0))
    @Test fun weekly(){
        val cmd=parse("Каждый понедельник в 10:30 напомни про совещание")
        assertEquals(7,cmd.repeatDays)
        assertEquals(now.plusDays(4).withHour(10).withMinute(30).withSecond(0).toInstant().toEpochMilli(),cmd.at)
    }
    @Test fun ambiguous(){
        listOf("Завтра в восемь напомни про документы","Напомни купить хлеб","Завтра утром",
            "Сегодня вечером напомни","в 27:00 позвонить","через 0 минут позвонить","напомни через 5 минут",
            "напомни через час в 19:00 позвонить","напомни в 08:20 позвонить","через 1 час 30 минут позвонить").forEach {
            assertEquals(it,IntentType.CLARIFY,parse(it).type)
        }
    }
    @Test fun orderNumber(){assertEquals("номер заказа 1456",parse("Запомни номер заказа 1456").text)}
    @Test fun shopping(){assertEquals("хлеб\nмолоко\nсыр",parse("Купить хлеб, молоко и сыр").text)}
    @Test fun important(){assertEquals(2,parse("Запиши важную мысль").priority)}
    @Test fun today(){assertEquals(IntentType.TODAY,parse("Какие у меня сегодня дела?").type)}
    @Test fun find(){assertEquals("документы",parse("Найди заметку про документы").text)}
    @Test fun yesterday(){
        val cmd=parse("Эй, Реми, что я записывал вчера вечером?")
        assertEquals("2026-12-16",cmd.day);assertTrue(cmd.evening);assertEquals("",cmd.text)
    }
    @Test fun postpone(){
        val cmd=parse("Отложи на пять минут")
        assertEquals(IntentType.SNOOZE,cmd.type);assertEquals(now.plusMinutes(5).toInstant().toEpochMilli(),cmd.at)
    }
    @Test fun done(){assertEquals(IntentType.DONE,parse("Я уже сделал").type)}
    @Test fun english(){
        val cmd=parse("Hey, Remi, remind me in fifteen minutes to call mom")
        assertEquals(now.plusMinutes(15).toInstant().toEpochMilli(),cmd.at);assertEquals("call mom",cmd.text)
        checkTime("remind me tomorrow at 8 pm to call mom",now.plusDays(1).withHour(20).withMinute(0).withSecond(0))
    }
    @Test fun snoozeDoesNotShiftWeeklyCadence(){
        val anchor=now.toInstant().toEpochMilli()
        val entry=Entry(title="Weekly",due=anchor,repeatDays=7).snooze(anchor+900000)
        assertEquals(anchor,entry.anchor)
        assertEquals(anchor+7*86400000L,nextOccurrence(entry.anchor,7,anchor+900000))
    }
    @Test fun clarifyMorning(){
        val text=Commands.clarify("Завтра в восемь напомни про документы","утром")
        checkTime(text,now.plusDays(1).withHour(8).withMinute(0).withSecond(0))
    }
    @Test fun clarifyMissingTime(){
        val text=Commands.clarify("Напомни купить хлеб","через пятнадцать минут")
        checkTime(text,now.plusMinutes(15))
    }
    @Test fun clarifyMissingSubject(){
        val text=Commands.clarify("Напомни через 15 минут","вынести мусор")
        assertEquals("вынести мусор",parse(text).text)
    }
    @Test fun halfHour()=checkTime("Через полчаса забрать посылку",now.plusMinutes(30))
    @Test fun noGuessForAmbiguousRequest(){
        val text=Commands.clarify("Завтра в восемь напомни о встрече","")
        assertEquals(IntentType.CLARIFY,parse(text).type)
    }
    @Test fun recognizerVariants(){
        for(s in listOf("эй риме напомни мне через пятнадцать минут позвонить маме",
            "напомним мне через пятнадцать минут позвонить маме")){
            val cmd=parse(s)
            assertEquals("позвонить маме",cmd.text)
            assertEquals(now.plusMinutes(15).toInstant().toEpochMilli(),cmd.at)
        }
    }
}
