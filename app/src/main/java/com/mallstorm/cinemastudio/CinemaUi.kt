package com.mallstorm.cinemastudio
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.graphics.SolidColor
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
   "settings"->{
    val gear=Path()
    for(i in 0 until 32){val a=(i-0.5)*Math.PI/16;val r=if(i%4<2)10.5 else 8.0
     val x=((12+r*kotlin.math.cos(a))*u).toFloat();val y=((12+r*kotlin.math.sin(a))*u).toFloat()
     if(i==0)gear.moveTo(x,y) else gear.lineTo(x,y)}
    gear.close();drawPath(gear,tint,style=Stroke(1.6f*u));drawCircle(tint,3.2f*u,p(12f,12f),style=Stroke(1.6f*u))
   }
   "gallery"->{rect(3f,4f,18f,16f);drawCircle(tint,1.8f*u,p(8.5f,9f));line(4f,18f,10f,12.5f);line(10f,12.5f,14f,16f);line(14f,16f,17f,13.5f);line(17f,13.5f,21f,17f)}
   "switch"->{rect(2f,7f,20f,14f);line(7f,7f,9f,3f);line(9f,3f,15f,3f);line(15f,3f,17f,7f);drawArc(tint,200f,140f,false,p(8f,10f),Size(8f*u,8f*u),style=Stroke(1.5f*u));drawArc(tint,20f,140f,false,p(8f,10f),Size(8f*u,8f*u),style=Stroke(1.5f*u))}
   "frame"->{for(x in listOf(3f,21f))for(y in listOf(3f,21f)){line(x,y,if(x<12f)x+5 else x-5,y);line(x,y,x,if(y<12f)y+5 else y-5)};line(8f,12f,16f,12f);line(12f,8f,12f,16f)}
   "ev"->{rect(3f,3f,18f,18f);line(3f,21f,21f,3f);line(6f,8f,11f,8f);line(8.5f,5.5f,8.5f,10.5f);line(13f,17f,18f,17f)}
   "undo"->{line(4f,9f,9f,4f);line(4f,9f,9f,14f);line(4f,9f,15f,9f);drawArc(tint,270f,180f,false,p(10f,9f),Size(10f*u,10f*u),style=Stroke(1.6f*u));line(15f,19f,9f,19f)}
   "redo"->{line(20f,9f,15f,4f);line(20f,9f,15f,14f);line(20f,9f,9f,9f);drawArc(tint,90f,180f,false,p(4f,9f),Size(10f*u,10f*u),style=Stroke(1.6f*u));line(9f,19f,15f,19f)}
   "mic"->{drawRoundRect(tint,p(9f,2f),Size(6f*u,12f*u),androidx.compose.ui.geometry.CornerRadius(3f*u),style=Stroke(1.6f*u));drawArc(tint,0f,180f,false,p(5f,5f),Size(14f*u,13f*u),style=Stroke(1.6f*u));line(12f,18f,12f,22f);line(8f,22f,16f,22f)}
   "flag"->{line(5f,3f,5f,21f);line(5f,4f,19f,4f);line(19f,4f,15f,8.5f);line(15f,8.5f,19f,13f);line(19f,13f,5f,13f)}
   "text"->{line(4f,5f,20f,5f);line(12f,5f,12f,20f);line(8f,20f,16f,20f);line(4f,5f,4f,8f);line(20f,5f,20f,8f)}
   "magnet"->{line(5f,8f,10f,8f);line(14f,8f,19f,8f);line(5f,4f,5f,13f);line(10f,4f,10f,13f);line(14f,4f,14f,13f);line(19f,4f,19f,13f);drawArc(tint,0f,180f,false,p(5f,6f),Size(14f*u,14f*u),style=Stroke(1.6f*u));drawArc(tint,0f,180f,false,p(10f,11f),Size(4f*u,4f*u),style=Stroke(1.6f*u))}
   "gap"->{line(3f,5f,3f,19f);line(21f,5f,21f,19f);line(6f,12f,10f,12f);line(10f,12f,7f,9f);line(10f,12f,7f,15f);line(18f,12f,14f,12f);line(14f,12f,17f,9f);line(14f,12f,17f,15f)}
   "join"->{rect(2f,8f,9f,8f);rect(13f,8f,9f,8f);line(8f,12f,16f,12f)}
   "unlink"->{rect(2f,9f,8f,6f);rect(14f,9f,8f,6f);line(10f,4f,14f,20f)}
   "tracks"->{rect(3f,4f,18f,4f);rect(3f,10f,13f,4f);rect(3f,16f,16f,4f)}
   "sliders"->{for(i in 0..2){val y=6f+i*6;line(3f,y,21f,y);drawCircle(tint,2.4f*u,p(listOf(15f,8f,13f)[i],y))}}
   "back"->{line(15f,4f,7f,12f);line(7f,12f,15f,20f)}
   "forward"->{line(9f,4f,17f,12f);line(17f,12f,9f,20f)}
   "target"->{drawCircle(tint,7f*u,p(12f,12f),style=Stroke(1.6f*u));line(12f,2f,12f,8f);line(12f,16f,12f,22f);line(2f,12f,8f,12f);line(16f,12f,22f,12f)}
   "close"->{line(6f,6f,18f,18f);line(18f,6f,6f,18f)}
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
        modifier.clip(shape).background(if (active && enabled) CinemaPalette.Active else CinemaPalette.Control)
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

internal enum class StudioSection(val label: String, val icon: String? = null, val tab: Boolean = false) {
    Camera("CAM", tab = true), Editor(uiText(R.string.ui_bf42b8108e76), tab = true),
    Export(uiText(R.string.ui_1e9bd14c8cc6), tab = true),
    // Opened from the camera, so it has no tab of its own.
    Lighting(uiText(R.string.ui_8024ce33017d)),
    Projects(uiText(R.string.ui_5029f02d0a94), "folder"),
    Media(uiText(R.string.ui_0a20ddc9928f), "gallery"), Settings(uiText(R.string.ui_985b5e0f2ccf), "settings"),
}

@Composable
internal fun CinemaTopBar(
    selected: StudioSection, navigationEnabled: Boolean, onSelect: (StudioSection) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth().background(CinemaPalette.Background)) {
        val wide = maxWidth >= 700.dp
        if (wide) {
            Row(Modifier.fillMaxWidth().height(36.dp).padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                TopBarBrand()
                TopBarTabs(selected, navigationEnabled, true, Modifier.weight(1f).padding(horizontal = 14.dp), onSelect)
                TopBarIcons(selected, navigationEnabled, 9, onSelect)
            }
        } else {
            // Portrait: the section tabs get their own row so none of them scrolls out of view.
            Column(Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth().height(34.dp).padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    TopBarBrand()
                    Spacer(Modifier.weight(1f))
                    TopBarIcons(selected, navigationEnabled, 6, onSelect)
                }
                TopBarTabs(selected, navigationEnabled, false,
                    Modifier.fillMaxWidth().padding(horizontal = 6.dp), onSelect)
            }
        }
    }
}

@Composable
private fun TopBarBrand() {
    CinemaIcon("brand", Modifier.size(24.dp), CinemaPalette.Accent)
    Text("Cinema Studio Pro", Modifier.padding(start = 9.dp), fontSize = 15.sp,
        fontWeight = FontWeight.Bold, color = CinemaPalette.Text, maxLines = 1)
}

@Composable
private fun TopBarTabs(
    selected: StudioSection, enabled: Boolean, wide: Boolean, modifier: Modifier, onSelect: (StudioSection) -> Unit,
) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(if (wide) 8.dp else 2.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically) {
        StudioSection.entries.filter { it.tab }.forEach { section ->
            val active = section == selected || (section == StudioSection.Camera && selected == StudioSection.Lighting)
            val shape = RoundedCornerShape(6.dp)
            // In the narrow layout the width follows the caption length.
            val size = if (wide) Modifier.widthIn(min = 110.dp) else
                Modifier.weight(section.label.length.coerceAtLeast(4).toFloat())
            Box(
                size.height(28.dp).clip(shape)
                    .background(if (active) CinemaPalette.ActiveFill else SolidColor(Color.Transparent))
                    .border(1.dp, if (active) CinemaPalette.Accent.copy(alpha = .55f) else Color.Transparent, shape)
                    .clickable(enabled = enabled, role = Role.Tab) { onSelect(section) }
                    .padding(horizontal = if (wide) 10.dp else 1.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(section.label, fontSize = if (wide) 10.sp else 9.sp, fontWeight = FontWeight.Bold,
                    color = if (active) CinemaPalette.Text else Color(0xFFD5DDE5), maxLines = 1)
            }
        }
    }
}

@Composable
private fun TopBarIcons(selected: StudioSection, enabled: Boolean, gap: Int, onSelect: (StudioSection) -> Unit) {
    StudioSection.entries.filter { it.icon != null }.forEach { section ->
        Box(
            Modifier.padding(start = gap.dp).size(32.dp).clip(CinemaPalette.Shape)
                .background(if (section == selected) CinemaPalette.Active else Color.Transparent)
                .clickable(enabled = enabled, role = Role.Tab) { onSelect(section) }
                .semantics { contentDescription = section.label },
            contentAlignment = Alignment.Center,
        ) {
            CinemaIcon(section.icon.orEmpty(), Modifier.size(19.dp),
                if (section == selected) CinemaPalette.Accent else CinemaPalette.Text)
        }
    }
}
