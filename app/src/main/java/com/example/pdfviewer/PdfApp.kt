package com.example.pdfviewer

import android.app.Application
import androidx.appcompat.app.AppCompatDelegate

class PdfApp : Application() {
    lateinit var books: BookRepository
        private set
    lateinit var settings: Settings
        private set

    override fun onCreate() {
        super.onCreate()
        books = BookRepository(this)
        settings = Settings(this)
        AppCompatDelegate.setDefaultNightMode(settings.theme.nightMode)
    }
}

val android.content.Context.app: PdfApp get() = applicationContext as PdfApp
