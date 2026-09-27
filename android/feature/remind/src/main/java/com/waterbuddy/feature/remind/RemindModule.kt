package com.waterbuddy.feature.remind

import com.waterbuddy.core.data.domain.ReminderAlerts
import com.waterbuddy.core.data.domain.ReminderRescheduler
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
abstract class RemindModule {
    @Binds
    abstract fun rescheduler(impl: ReminderScheduler): ReminderRescheduler

    @Binds
    abstract fun alerts(impl: ReminderNotifier): ReminderAlerts
}
