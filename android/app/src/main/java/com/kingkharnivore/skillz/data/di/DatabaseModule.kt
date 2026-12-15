package com.kingkharnivore.skillz.data.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStore
import com.kingkharnivore.skillz.data.model.dao.DeckDao
import androidx.room.Room
import com.kingkharnivore.skillz.data.model.SkillzDatabase
import com.kingkharnivore.skillz.data.model.dao.ActiveArcRunDao
import com.kingkharnivore.skillz.data.model.dao.ArcPlanDao
import com.kingkharnivore.skillz.data.model.dao.ArcMetadataDao
import com.kingkharnivore.skillz.data.model.dao.FlowPlanDao
import com.kingkharnivore.skillz.data.model.dao.health.FlowHealthDao
import com.kingkharnivore.skillz.data.model.dao.shell.IdeaGroveDao
import com.kingkharnivore.skillz.data.model.dao.OngoingSessionDao
import com.kingkharnivore.skillz.data.model.dao.PulseDao
import com.kingkharnivore.skillz.data.model.dao.SessionDao
import com.kingkharnivore.skillz.data.model.dao.TagDao
import com.kingkharnivore.skillz.data.model.dao.ChronicleDao
import com.kingkharnivore.skillz.data.model.migration.SkillzDatabaseMigrations
import com.kingkharnivore.skillz.utils.arc.ArcPrefs
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideDatabase(
        @ApplicationContext context: Context
    ): SkillzDatabase {
        return Room.databaseBuilder(
            context,
            SkillzDatabase::class.java,
            "skillz_db"
        )
            .addMigrations(*SkillzDatabaseMigrations.ALL_MIGRATIONS)
            .build()
    }

    @Provides
    fun provideDeckDao(db: SkillzDatabase): DeckDao = db.deckDao()

    @Provides
    fun provideTagDao(db: SkillzDatabase): TagDao = db.tagDao()

    @Provides
    fun provideSessionDao(db: SkillzDatabase): SessionDao = db.sessionDao()

    @Provides
    fun providePulseDao(db: SkillzDatabase): PulseDao = db.pulseDao()

    @Provides
    fun provideIdeaGroveDao(db: SkillzDatabase): IdeaGroveDao = db.ideaGroveDao()

    @Provides
    fun provideOngoingSessionDao(db: SkillzDatabase): OngoingSessionDao =
        db.ongoingSessionDao()

    @Provides
    fun provideFlowPlanDao(db: SkillzDatabase): FlowPlanDao = db.flowPlanDao()

    @Provides
    fun provideArcPlanDao(db: SkillzDatabase): ArcPlanDao = db.arcPlanDao()

    @Provides
    fun provideActiveArcRunDao(db: SkillzDatabase): ActiveArcRunDao =
        db.activeArcRunDao()

    @Provides
    fun provideArcMetadataDao(db: SkillzDatabase): ArcMetadataDao = db.arcMetadataDao()

    @Provides
    fun provideFlowHealthDao(db: SkillzDatabase): FlowHealthDao = db.flowHealthDao()

    @Provides
    fun provideChronicleDao(db: SkillzDatabase): ChronicleDao = db.chronicleDao()

    @Provides
    @Singleton
    fun provideArcPrefs(ds: DataStore<Preferences>): ArcPrefs = ArcPrefs(ds)

    private val Context.skillzDataStore: DataStore<Preferences> by preferencesDataStore(
        name = "skillz_prefs"
    )

    @Provides
    @Singleton
    fun providePreferencesDataStore(
        @ApplicationContext context: Context
    ): DataStore<Preferences> = context.skillzDataStore
}
