package com.barbar.tilawa.ui
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import com.barbar.tilawa.R
// Calm minimal identity (approved design)
val Gold=Color(0xFFB08A3E); val GoldLight=Color(0xFFE8D9A8); val Cream=Color(0xFFFBF6EC)
val warshFont=FontFamily(Font(R.font.scheherazade))
val hafsFont=FontFamily(Font(R.font.amiri))
val naskhFont=FontFamily(Font(R.font.notonaskh))
data class ThemeDef(val name:String,val bg:Color,val card:Color,val text:Color,val dark:Boolean)
val THEMES=listOf(
 ThemeDef("أبيض",Color(0xFFFFFFFF),Color(0xFFF5F2EA),Color(0xFF17130E),false),
 ThemeDef("مظلم",Color(0xFF000000),Color(0xFF141414),Color(0xFFF5F0E6),true))
@Composable fun TilawaTheme(t:ThemeDef,content:@Composable ()->Unit){
 val scheme=if(t.dark)darkColorScheme(primary=Color(0xFFD4B067),background=t.bg,surface=t.card,onBackground=t.text,onSurface=t.text,onPrimary=Color(0xFF17130E),outline=Color(0xFF8A7A5C))
  else lightColorScheme(primary=Gold,background=t.bg,surface=t.card,onBackground=t.text,onSurface=t.text,onPrimary=Color.White,secondary=Color(0xFF8A7A5C),outline=Color(0xFFE6DAB8))
 MaterialTheme(colorScheme=scheme,content=content) }
