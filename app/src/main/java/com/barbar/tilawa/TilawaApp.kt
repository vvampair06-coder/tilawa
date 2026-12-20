package com.barbar.tilawa
import android.app.Application
import com.barbar.tilawa.data.*
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin
import org.koin.dsl.module
class TilawaApp:Application(){ override fun onCreate(){super.onCreate()
 try{ startKoin{ androidContext(this@TilawaApp); modules(module{
  single{TilawaDb.get(androidContext())}; single{get<TilawaDb>().dao()}; single{Prefs.get(androidContext())} }) } }
 catch(e:Exception){ /* already started / DI failure must not crash launch */ } } }
