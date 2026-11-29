package com.mallstorm.cinemastudio
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight

@Composable fun CinemaIcon(name:String,modifier:Modifier=Modifier.size(22.dp),tint:Color=Color.White){
 Canvas(modifier){
  val u=size.minDimension/24f
  fun p(x:Float,y:Float)=Offset(x*u,y*u)
  fun line(x:Float,y:Float,a:Float,b:Float)=drawLine(tint,p(x,y),p(a,b),1.6f*u,StrokeCap.Round)
  fun rect(x:Float,y:Float,w:Float,h:Float)=drawRect(tint,p(x,y),Size(w*u,h*u),style=Stroke(1.6f*u))
  when(name){
   "brand"->{
    rect(2f,9f,20f,13f);line(2f,9f,21f,4f);line(2f,5f,20f,0.5f)
    for(i in 0..3)line(3f+i*5,4.8f-i*1.2f,6f+i*5,7.8f-i*1.2f)
    drawCircle(tint,3f*u,p(12f,15.5f),style=Stroke(1.6f*u))
    line(2f,12f,5f,12f);line(19f,12f,22f,12f)
   }
   "play"->{val path=Path().apply{moveTo(7f*u,4f*u);lineTo(20f*u,12f*u);lineTo(7f*u,20f*u);close()};drawPath(path,tint)}
   "pause"->{line(8f,5f,8f,19f);line(16f,5f,16f,19f)}
   "split"->{line(3f,4f,21f,20f);line(3f,20f,21f,4f);drawCircle(tint,2.5f*u,p(4f,5f),style=Stroke(1.5f*u));drawCircle(tint,2.5f*u,p(4f,19f),style=Stroke(1.5f*u))}
   "trash"->{line(4f,6f,20f,6f);line(9f,3f,15f,3f);line(6f,6f,7f,21f);line(18f,6f,17f,21f);line(7f,21f,17f,21f);line(10f,10f,10f,17f);line(14f,10f,14f,17f)}
   "plus"->{line(5f,12f,19f,12f);line(12f,5f,12f,19f)}
   "lock"->{rect(5f,10f,14f,11f);drawArc(tint,180f,180f,false,p(8f,4f),Size(8f*u,10f*u),style=Stroke(1.6f*u))}
   "download"->{line(12f,3f,12f,16f);line(7f,11f,12f,16f);line(12f,16f,17f,11f);line(4f,20f,20f,20f)}
   "camera"->{rect(2f,7f,20f,14f);line(7f,7f,9f,3f);line(9f,3f,15f,3f);line(15f,3f,17f,7f);drawCircle(tint,4f*u,p(12f,14f),style=Stroke(1.6f*u))}
   "film"->{rect(2f,9f,20f,13f);line(2f,9f,21f,3f);line(2f,5f,20f,0f);for(i in 0..3)line(4f+i*5,4f-i,7f+i*5,7f-i)}
   "folder"->{line(2f,5f,9f,5f);line(9f,5f,12f,8f);line(12f,8f,22f,8f);line(22f,8f,22f,20f);line(22f,20f,2f,20f);line(2f,20f,2f,5f)}
   "sun"->{drawCircle(tint,4f*u,p(12f,12f));for(i in 0..7){val a=i*Math.PI/4;line((12+7*kotlin.math.cos(a)).toFloat(),(12+7*kotlin.math.sin(a)).toFloat(),(12+10*kotlin.math.cos(a)).toFloat(),(12+10*kotlin.math.sin(a)).toFloat())}}
   "grid"->{for(i in 0..2){line(3f,3f+i*9,21f,3f+i*9);line(3f+i*9,3f,3f+i*9,21f)}}
   "audio"->{for(i in 0..4){val h=listOf(5f,12f,18f,9f,14f)[i];line(4f+i*4,12-h/2,4f+i*4,12+h/2)}}
   "histogram"->{for(i in 0..2){val path=Path().apply{moveTo(1f*u,22f*u);quadraticBezierTo((5+i*4)*u,21f*u,(8+i*4)*u,4f*u);quadraticBezierTo((12+i*4)*u,18f*u,23f*u,22f*u);close()};drawPath(path,listOf(Color.Red,Color.Green,Color.Cyan)[i].copy(alpha=.65f))}}
   "clock"->{drawCircle(tint,9f*u,p(12f,12f),style=Stroke(1.6f*u));line(12f,12f,12f,6f);line(12f,12f,16f,14f)}
   "battery"->{rect(2f,6f,18f,12f);line(22f,10f,22f,14f)}
   "disk"->{rect(5f,2f,14f,20f);rect(8f,5f,8f,6f)}
   "settings"->{drawCircle(tint,8f*u,p(12f,12f),style=Stroke(2f*u));drawCircle(tint,3f*u,p(12f,12f),style=Stroke(1.5f*u));for(i in 0..3){val a=i*Math.PI/2;line((12+8*kotlin.math.cos(a)).toFloat(),(12+8*kotlin.math.sin(a)).toFloat(),(12+11*kotlin.math.cos(a)).toFloat(),(12+11*kotlin.math.sin(a)).toFloat())}}
   else->for(i in 0..2)drawCircle(tint,1.7f*u,p(5f+i*7,12f))
  }
 }
}
@Composable
internal fun CinemaTool(
    icon: String, modifier: Modifier = Modifier, active: Boolean = false, enabled: Boolean = true,
    round: Boolean = false, label: String = icon, action: () -> Unit,
) {
    val shape = if (round) RoundedCornerShape(50) else CinemaPalette.Shape
    Box(
        modifier.clip(shape).background(if (active && enabled) CinemaPalette.Active else CinemaPalette.Panel)
            .border(1.dp, if (active && enabled) CinemaPalette.Accent else CinemaPalette.Border, shape)
            .clickable(enabled = enabled, role = Role.Button, onClick = action)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        CinemaIcon(icon, tint = when {
            !enabled -> CinemaPalette.Disabled
            active -> CinemaPalette.Accent
            else -> CinemaPalette.Text
        })
    }
}

internal enum class StudioSection(val label: String, val icon: String? = null) {
    Camera("CAM"), Editor(uiText(R.string.ui_bf42b8108e76)), Sound(uiText(R.string.ui_affc0ffd639b)), Laboratory(uiText(R.string.ui_0e8381b57b6f)),
    Lighting(uiText(R.string.ui_8024ce33017d)), Export(uiText(R.string.ui_1e9bd14c8cc6)), Projects(uiText(R.string.ui_5029f02d0a94), "folder"),
    Media(uiText(R.string.ui_0a20ddc9928f), "film"), Settings(uiText(R.string.ui_985b5e0f2ccf), "settings"),
}

@Composable
internal fun CinemaTopBar(
    selected: StudioSection, navigationEnabled: Boolean, onSelect: (StudioSection) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth().background(CinemaPalette.Panel)) {
        val wide = maxWidth >= 660.dp
        Row(
            Modifier.fillMaxWidth().height(35.dp).padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            CinemaIcon("brand", Modifier.size(23.dp), CinemaPalette.Accent)
            if (wide) Text("Cinema Studio Pro", fontSize = 15.sp, fontWeight = FontWeight.Bold,
                color = CinemaPalette.Text, maxLines = 1)
            Row(
                Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(if (wide) 5.dp else 3.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StudioSection.entries.takeWhile { it.icon == null }.forEach { section ->
                    val active = section == selected
                    Box(
                        Modifier.height(29.dp).widthIn(min = if (wide) 54.dp else 40.dp)
                            .clip(CinemaPalette.Shape)
                            .background(if (active) Brush.verticalGradient(listOf(
                                Color(0xFF275A73), Color(0xFF123142),
                            )) else Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent)))
                            .clickable(enabled = navigationEnabled, role = Role.Tab) { onSelect(section) }
                            .padding(horizontal = if (wide) 7.dp else 5.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(section.label, fontSize = if (wide) 10.sp else 9.sp,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                            color = if (active) CinemaPalette.Text else Color(0xFFD9E1E8), maxLines = 1)
                    }
                }
            }
            StudioSection.entries.filter { it.icon != null }.forEach { section ->
                CinemaTool(section.icon.orEmpty(), Modifier.size(32.dp), active = section == selected,
                    label = section.label, enabled = navigationEnabled) { onSelect(section) }
            }
        }
    }
}
