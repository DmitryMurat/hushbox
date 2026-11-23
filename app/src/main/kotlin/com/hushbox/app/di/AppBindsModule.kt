package com.hushbox.app.di

import com.hushbox.app.crash.CrashReporter
import com.hushbox.app.crash.FirebaseCrashReporter
import com.hushbox.app.notification.HideDecisionSnapshotMirror
import com.hushbox.app.notification.HideDecisionSnapshotStore
import com.hushbox.app.notification.HushboxStatusNotifier
import com.hushbox.app.notification.OngoingSnoozeCache
import com.hushbox.app.notification.OngoingSnoozeChannels
import com.hushbox.app.notification.StatusNotifierRefresher
import com.hushbox.app.widget.GlanceWidgetUpdater
import com.hushbox.app.widget.WidgetUpdater
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class AppBindsModule {

    @Binds
    @Singleton
    abstract fun bindTimeProvider(impl: SystemTimeProvider): TimeProvider

    @Binds
    @Singleton
    abstract fun bindCrashReporter(impl: FirebaseCrashReporter): CrashReporter

    @Binds
    @Singleton
    abstract fun bindWidgetUpdater(impl: GlanceWidgetUpdater): WidgetUpdater

    @Binds
    @Singleton
    abstract fun bindStatusNotifierRefresher(impl: HushboxStatusNotifier): StatusNotifierRefresher

    @Binds
    @Singleton
    abstract fun bindOngoingSnoozeChannels(impl: OngoingSnoozeCache): OngoingSnoozeChannels

    @Binds
    @Singleton
    abstract fun bindHideDecisionSnapshotMirror(impl: HideDecisionSnapshotStore): HideDecisionSnapshotMirror
}
