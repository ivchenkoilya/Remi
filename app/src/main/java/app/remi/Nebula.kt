package app.remi

import android.content.*
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import java.time.*
import kotlin.math.*

val Space=Color(0xFF050B18)
val SurfaceBlue=Color(0xFF101D35)
val Electric=Color(0xFF245CFF)
val Cyan=Color(0xFF38BDF8)
val Sky=Color(0xFF9EC5FF)
val White=Color(0xFFF0F6FF)
val Muted=Color(0xFF99ACCA)
val Pink=Color(0xFFFF91B3)
val line=Color(0x304884D0)
val colors=listOf(Cyan,Color(0xFF8AABFF),Color(0xFFB098FF),Color(0xFF78D9FB),Pink,Color(0xFFFFBE89))
val symbols=listOf("star","case","heart","cart","idea","book","card","people","folder")
val LocalOptions=staticCompositionLocalOf { Options() }
val O:Options @Composable get()=LocalOptions.current

private val outlines=mapOf(
    "home" to "M3 10 L12 3 21 10 V20 Q21 21 20 21 H15 V14 H9 V21 H4 Q3 21 3 20Z",
    "note" to "M6 3H18Q20 3 20 5V15L14 21H6Q4 21 4 19V5Q4 3 6 3ZM14 21V15H20M8 8H16M8 12H12",
    "calendar" to "M5 5H19Q21 5 21 7V19Q21 21 19 21H5Q3 21 3 19V7Q3 5 5 5ZM3 10H21M7 3V7M17 3V7M8 15L11 18 16 13",
    "settings" to "M4 6H13M18 6H20M4 12H6M11 12H20M4 18H13M18 18H20M13 6a2.5 2.5 0 1 0 5 0a2.5 2.5 0 1 0 -5 0M6 12a2.5 2.5 0 1 0 5 0a2.5 2.5 0 1 0 -5 0M13 18a2.5 2.5 0 1 0 5 0a2.5 2.5 0 1 0 -5 0",
    "search" to "M4 10.5a6.5 6.5 0 1 0 13 0a6.5 6.5 0 1 0 -13 0M15.5 15.5L21 21",
    "check" to "M4 12L9 17 20 6", "close" to "M6 6L18 18M6 18L18 6","plus" to "M4 12H20M12 4V20",
    "back" to "M10 5L3 12 10 19M3 12H21","right" to "M9 5L16 12 9 19",
    "alarm" to "M6 10a6 6 0 1 1 12 0Q18 14 21 17H3Q6 14 6 10ZM10 20Q12 22 14 20M12 2V4",
    "voice" to "M3 10V14M7.5 6V18M12 3V21M16.5 7V17M21 10V14",
    "star" to "M12 2L15 9 22 10 17 15 18 22 12 18 6 22 7 15 2 10 9 9Z",
    "case" to "M3 7H21V20H3ZM8 7V4H16V7M3 12Q12 16 21 12M12 12V15",
    "heart" to "M12 21C-8 9 6 -1 12 7C18 -1 32 9 12 21Z",
    "cart" to "M2 4H5L8 16H19L22 7H6M9 20H10M17 20H18",
    "idea" to "M9 17Q9 15 7 13A7 7 0 1 1 17 13Q15 15 15 17ZM10 21H14",
    "book" to "M3 4Q9 3 12 6Q15 3 21 4V19Q15 18 12 21Q9 18 3 19ZM12 6V21",
    "card" to "M3 5H21V19H3ZM3 10H21M7 15H11",
    "people" to "M3 21Q3 14 10 14T17 21M6 7a4 4 0 1 0 8 0a4 4 0 1 0 -8 0M18 4Q23 7 18 11M19 15Q22 17 22 21",
    "folder" to "M3 4H9L12 7H21V20H3Z","pin" to "M8 3H16L15 11 19 15H5L9 11ZM12 15V22",
    "trash" to "M4 6H20M9 6V3H15V6M6 6L7 21H17L18 6M10 10V17M14 10V17",
    "photo" to "M3 4H21V20H3ZM3 16L8 11 14 17 17 14 21 18M15 9H16",
    "edit" to "M4 16L17 3 21 7 8 20 3 21ZM14 6L18 10",
    "mic" to "M9 6a3 3 0 1 1 6 0V12a3 3 0 1 1 -6 0ZM5 11Q5 18 12 18Q19 18 19 11M12 18V22",
    "spark" to "M12 1Q13 11 23 12Q13 13 12 23Q11 13 1 12Q11 11 12 1Z"
)
@Composable fun Glyph(key:String,color:Color=Sky,dp:Int=22){
    val p=remember(key) { androidx.compose.ui.graphics.vector.PathParser().parsePathString(outlines.getValue(key)).toPath() }
    Canvas(Modifier.size(dp.dp)) {
        scale(size.width/24f,Offset.Zero) { drawPath(p,color,style=Stroke(1.75f,cap=StrokeCap.Round,join=StrokeJoin.Round)) }
    }
}
@Composable fun Tap(icon:String,label:String,tint:Color=White,fill:Color=SurfaceBlue,action:()->Unit){
    val c=LocalContext.current
    Box(Modifier.size(46.dp).clip(CircleShape).background(fill).border(1.dp,line,CircleShape)
        .semantics{contentDescription=label}.clickable { c.pulse();action() },contentAlignment=Alignment.Center){ Glyph(icon,tint) }
}
@Composable fun Tag(label:String,on:Boolean=false,icon:String?=null,tint:Color=Sky,action:()->Unit) {
    val c=LocalContext.current
    Row(Modifier.heightIn(min=42.dp).clip(CircleShape).background(if(on) Electric.copy(.37f) else SurfaceBlue.copy(.85f))
        .border(1.dp,if(on) Cyan.copy(.7f) else line,CircleShape).clickable { c.pulse(Cue.TAB);action() }.padding(horizontal=14.dp,vertical=10.dp),
        horizontalArrangement=Arrangement.spacedBy(7.dp),verticalAlignment=Alignment.CenterVertically){
        if(icon!=null) Glyph(icon,tint,17)
        Text(label,color=if(on) White else Color(0xFFDCE8FE),fontSize=14.sp,maxLines=2)
    }
}
@Composable fun Glass(modifier:Modifier=Modifier,accent:Boolean=false,click:(()->Unit)?=null,content:@Composable ColumnScope.()->Unit){
    val shape=RoundedCornerShape(24.dp)
    val c=LocalContext.current
    Column(modifier.fillMaxWidth().clip(shape).background(Brush.linearGradient(
        if(accent) listOf(Color(0xED173D80), Color(0xEB10234D),Color(0xE8122041))
        else listOf(Color(0xEC132340),Color(0xDE0C172D))))
        .border(1.dp,Brush.linearGradient(listOf(if(accent) Color(0x985896FB) else Color(0x445C86C6),line)),shape)
        .then(if(click==null) Modifier else Modifier.clickable { c.pulse();click() }).padding(17.dp),
        verticalArrangement=Arrangement.spacedBy(10.dp),content=content)
}
@Composable fun Header(text:String,action:String?=null,click:()->Unit={}){
    Row(Modifier.fillMaxWidth().heightIn(min=36.dp),verticalAlignment=Alignment.CenterVertically){
        Text(text,Modifier.weight(1f),fontSize=19.sp,fontWeight=FontWeight.SemiBold)
        if(action!=null) Text(action,Modifier.clip(CircleShape).clickable(onClick=click).padding(8.dp),color=Sky,fontSize=14.sp)
    }
}
@Composable fun Primary(text:String,modifier:Modifier=Modifier,enabled:Boolean=true,action:()->Unit) {
    val c=LocalContext.current
    Button(onClick={ c.pulse();action() },enabled=enabled,modifier=modifier.heightIn(min=52.dp),shape=RoundedCornerShape(18.dp),
        colors=ButtonDefaults.buttonColors(containerColor=Electric,contentColor=White)){
        Text(text,fontSize=16.sp,fontWeight=FontWeight.SemiBold)
    }
}
@Composable fun Field(value:String,hint:String,lines:Int=1,change:(String)->Unit) {
    OutlinedTextField(value,change,singleLine=lines==1,minLines=lines,maxLines=if(lines==1) 1 else 12,modifier=Modifier.fillMaxWidth(),
        shape=RoundedCornerShape(18.dp),label={Text(hint)},colors=OutlinedTextFieldDefaults.colors(
            unfocusedContainerColor=SurfaceBlue.copy(.65f),unfocusedBorderColor=line,focusedBorderColor=Cyan))
}
@Composable fun motion(seconds:Int=22):State<Float>{
    if(O.calm) return remember { mutableFloatStateOf(.9f) }
    return rememberInfiniteTransition(label="nebula").animateFloat(0f,(2*PI).toFloat(),
        infiniteRepeatable(tween(seconds*1000,easing=LinearEasing)),label="orbit")
}
@Composable fun Cosmos(){
    val t=motion(56)
    val stars=O.stars
    val coords=remember { val random=kotlin.random.Random(602); FloatArray(520){random.nextFloat()} }
    Canvas(Modifier.fillMaxSize().background(Space)) {
        val w=size.width;val h=size.height
        drawRect(Brush.radialGradient(listOf(Color(0xFF0B2656),Space),Offset(.56f*w,h*.25f),w*.88f))
        if(stars) for(i in coords.indices step 4){
            val a=coords[i+2]
            val x=(coords[i]+.014f*sin(t.value+6*a))*w
            val y=coords[i+1]*h
            drawCircle(Sky.copy(alpha=.14f+.45f*coords[i+3]+.12f*sin(t.value*6+40*a)),(.28f+.65f*a).dp.toPx(),Offset(x,y))
        }
    }
}
@Composable fun Orb(feedback:Feedback,click:()->Unit) {
    val phase=feedback.phase
    val t=motion(when(phase){Phase.PROCESSING->3;Phase.LISTENING->5;Phase.WAKING->4;Phase.SAVED->7;Phase.ERROR->10;else->15})
    val accent=when(phase){Phase.LISTENING->Color(0xFF64F1FF);Phase.SAVED->Color(0xFFBBADFF)
        Phase.ERROR->Pink;Phase.PROCESSING->Color(0xFF8DAAFF);Phase.WAKING->White;else->Cyan}
    val amp by animateFloatAsState(feedback.level,tween(120),label="amplitude")
    val label=O.t("Голосовой помощник","Talk to Remi")
    Box(Modifier.fillMaxWidth().height(204.dp),contentAlignment=Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val a=t.value
            val r=size.height*(.369f+.009f*sin(2*a)+amp*.06f)
            val mid=center
            fun xy(x:Float,y:Float)=mid+Offset(x*r,y*r)
            fun glow(x:Float,y:Float,radius:Float,c:Color){
                val p=xy(x,y)
                drawCircle(Brush.radialGradient(listOf(c,c.copy(alpha=0f)),p,radius*r),radius*r,p)
            }
            glow(0f,0f,1.73f,Electric.copy(.74f))
            glow(-.58f,-.58f,.78f,accent.copy(.38f))
            glow(.68f,.44f,.92f,Electric.copy(.55f))
            rotate(-15f+sin(a)*6,mid){
                for(k in 0..1) {
                    val q=1.65f+k*.33f
                    drawOval(Sky.copy(.18f),xy(-q,-.46f),Size(2*q*r,.92f*r),style=Stroke(.7.dp.toPx()))
                    val x=q*cos(a+k*3.2f);val y=.46f*sin(a+k*3.2f)
                    glow(x,y,.13f,accent.copy(.8f))
                    drawCircle(White,1.7.dp.toPx(),xy(x,y))
                }
            }
            drawCircle(Brush.radialGradient(0f to Color(0xFF051633),.55f to Color(0xFF06246A),.82f to Electric,.96f to accent,1f to White,center=mid,radius=r),r)
            val disc=Path().apply { addOval(Rect(mid,r)) }
            clipPath(disc){
                glow(.4f,-.5f,.77f,Color(0xFF662DFF).copy(.82f))
                glow(-.63f,.35f,.83f,accent.copy(.76f))
                glow(.36f,.81f,.5f,accent)
                rotate(-24f+10f*cos(a)) {
                    for(i in 0..48) {
                        val j=i/48f
                        val path=Path()
                        for(l in 0..66) {
                            val x=l/33f-1
                            val y=(j-.5f)*1.6f*cos(x*2.7f+a)+(.14f+.23f*j+.1f*amp)*sin(4.4f*x+a*2+2*j)
                            val p=xy(x,y)
                            if(l==0) path.moveTo(p.x,p.y) else path.lineTo(p.x,p.y)
                        }
                        drawPath(path,if(i%6==0) White.copy(.56f) else accent.copy(.46f),style=Stroke(.55.dp.toPx()))
                    }
                }
                glow(0f,0f,.65f,Color(0xFF041540).copy(.95f))
                repeat(72) {
                    val f=it*2.39996f+a
                    val len=.98f*sqrt(it/72f)
                    drawCircle(White.copy(.25f+it%4*.12f),(.35f+it%3*.23f).dp.toPx(),xy(cos(f)*len,sin(f)*len))
                }
            }
            drawCircle(White.copy(.75f),r,style=Stroke(1.dp.toPx()))
            drawCircle(accent.copy(.35f),r*1.065f,style=Stroke(.65.dp.toPx()))
            if(phase==Phase.PROCESSING || phase==Phase.WAKING) drawArc(accent,360*a/6.283f,108f,false,xy(-1.1f,-1.1f),Size(r*2.2f,r*2.2f),style=Stroke(3.dp.toPx(),cap=StrokeCap.Round))
        }
        Box(Modifier.size(158.dp).clip(CircleShape).semantics{contentDescription=label}.clickable(onClick=click),contentAlignment=Alignment.Center){
            Glyph(when(phase){Phase.SAVED->"check";Phase.ERROR->"close";Phase.LISTENING->"voice";else->"mic"},White,40)
        }
    }
}
