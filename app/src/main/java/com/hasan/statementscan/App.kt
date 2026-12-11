package com.hasan.statementscan

import android.app.Application
import android.content.Context
import androidx.room.Room
import com.hasan.statementscan.data.AppDatabase
import com.hasan.statementscan.data.SettingsStore
import com.hasan.statementscan.ocr.ModelStore
import com.hasan.statementscan.ocr.PaddleOcrEngine
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class Services(ctx: Context) {
    val settings = SettingsStore(ctx)
    val db: AppDatabase = Room.databaseBuilder(ctx, AppDatabase::class.java, "scans.db").build()
    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .readTimeout(240, TimeUnit.SECONDS)
        .build()
    val modelStore = ModelStore(ctx)
    val paddle: PaddleOcrEngine by lazy { PaddleOcrEngine(modelStore) }
}

class App : Application() {
    lateinit var services: Services
        private set

    override fun onCreate() {
        super.onCreate()
        services = Services(applicationContext)
    }
}
