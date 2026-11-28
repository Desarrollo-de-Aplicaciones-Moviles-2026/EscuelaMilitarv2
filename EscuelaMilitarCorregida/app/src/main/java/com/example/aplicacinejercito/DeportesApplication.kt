package com.example.aplicacinejercito

import android.app.Application
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.aplicacinejercito.data.AppDatabase
import com.example.aplicacinejercito.data.Migraciones
import com.example.aplicacinejercito.data.Sincronizacion
import com.example.aplicacinejercito.data.SupabaseRest
import com.example.aplicacinejercito.repository.DeportesRepository
import com.example.aplicacinejercito.repository.PreferenciasRepository
import com.example.aplicacinejercito.viewmodel.AppViewModelFactory

class DeportesApplication : Application() {
    private val database by lazy {
        Room.databaseBuilder(this, AppDatabase::class.java, "gestion_deportiva.db").addMigrations(Migraciones.MIGRACION_1_2)
            .addCallback(object : RoomDatabase.Callback() {
                override fun onOpen(db: SupportSQLiteDatabase) { Sincronizacion.instalar(db) }
            }).build()
    }
    val factory by lazy {
        AppViewModelFactory(DeportesRepository(database, remoto = SupabaseRest()), PreferenciasRepository(this))
    }
}
