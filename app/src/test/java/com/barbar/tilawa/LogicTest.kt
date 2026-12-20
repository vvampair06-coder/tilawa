package com.barbar.tilawa
import com.barbar.tilawa.domain.*
import org.junit.Assert.*
import org.junit.Test
class LogicTest{
 @Test fun normalize(){assertEquals("الحمد لله",Arabic.normalize("ٱلْحَمْدُ لِلَّهِ"))
  assertEquals("ايه",Arabic.normalize("آيَةٌ"))}
 @Test fun alignment(){val r=align(listOf("الحمد","لله","رب"),listOf("الحمد","رب"),0)
  assertEquals(3,r.position);assertTrue(r.errors.isNotEmpty())}
 @Test fun prayer(){val p=prayerTimes(33.5731,-7.5898,1.0,2026,12,14,METHODS[0])
  assertTrue(p.fajr<p.sunrise&&p.sunrise<p.dhuhr&&p.dhuhr<p.asr&&p.asr<p.maghrib&&p.maghrib<p.isha)}
 @Test fun qibla(){val b=qiblaBearing(33.5731,-7.5898);assertTrue(b in 80.0..110.0)}
}
