package com.example.aplicacinejercito

import android.app.Application
import androidx.room.Room
import com.example.aplicacinejercito.data.AppDatabase
import com.example.aplicacinejercito.data.Migraciones
import com.example.aplicacinejercito.data.SesionApi
import com.example.aplicacinejercito.data.crearDeportesApi
import com.example.aplicacinejercito.data.crearClimaApi
import com.example.aplicacinejercito.repository.ClimaRepository
import com.example.aplicacinejercito.repository.DeportesRepository
import com.example.aplicacinejercito.repository.PreferenciasRepository
import com.example.aplicacinejercito.viewmodel.AppViewModelFactory

class DeportesApplication : Application() {
    private val sesion = SesionApi()
    private val database by lazy {
        Room.databaseBuilder(this, AppDatabase::class.java, "gestion_deportiva_api.db")
            .addMigrations(Migraciones.MIGRACION_1_2, Migraciones.MIGRACION_2_3, Migraciones.MIGRACION_3_4).build()
    }
    val factory by lazy {
        AppViewModelFactory(DeportesRepository(database,
            api = crearDeportesApi(BuildConfig.DEPORTES_API_URL, sesion), sesion = sesion), PreferenciasRepository(this), ClimaRepository(crearClimaApi()))
    }
}
