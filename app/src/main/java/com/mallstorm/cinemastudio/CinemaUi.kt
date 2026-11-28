package com.mallstorm.cinemastudio
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
@Composable fun CinemaTool(icon:String,modifier:Modifier=Modifier,active:Boolean=false,enabled:Boolean=true,round:Boolean=false,action:()->Unit){
 val shape=RoundedCornerShape(if(round)50 else 12)
 Box(modifier.background(Color(0xFF0B1118),shape).border(1.dp,if(active)Color(0xFF38BCEB) else Color(0xFF202C37),shape).clickable(enabled=enabled,onClick=action),contentAlignment=Alignment.Center){CinemaIcon(icon,tint=if(!enabled)Color.Gray else if(active)Color(0xFF38BCEB) else Color.White)}
}
@Composable fun CinemaTopBar(selected:Int,onSelect:(Int)->Unit){

 Row(Modifier.fillMaxWidth().height(35.dp).background(Color(0xFF0B1118)).padding(horizontal=8.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)){
 CinemaIcon("film",Modifier.size(23.dp),Color(0xFF38BCEB))
 Text("Cinema Studio Pro",fontSize=16.sp,fontWeight=FontWeight.Bold,color=Color.White)
 Spacer(Modifier.weight(.35f))
 listOf("CAM","МОНТАЖ","ЗВУК","ЛАБОРАТОРИЯ","СВЕТ","ЭКСПОРТ").forEachIndexed{i,label->
 Box(Modifier.weight(listOf(.48f,.75f,.55f,1.05f,.55f,.75f)[i]).height(27.dp).background(if(selected==i+1)Brush.verticalGradient(listOf(Color(0xFF285D78),Color(0xFF123347))) else Brush.verticalGradient(listOf(Color.Transparent,Color.Transparent)),RoundedCornerShape(5.dp)).clickable{onSelect(i+1)},contentAlignment=Alignment.Center){Text(label,fontSize=10.sp,fontWeight=FontWeight.Medium,color=Color.White,maxLines=1)}
 }
 Spacer(Modifier.weight(.65f))
 Box(Modifier.size(30.dp).clickable{onSelect(0)},contentAlignment=Alignment.Center){CinemaIcon("folder")}
 Box(Modifier.size(30.dp).clickable{onSelect(7)},contentAlignment=Alignment.Center){CinemaIcon("film")}
 }
}
