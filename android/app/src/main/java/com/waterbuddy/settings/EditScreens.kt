package com.waterbuddy.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.waterbuddy.core.designsystem.PrimaryButton
import com.waterbuddy.onboarding.DayForm
import com.waterbuddy.onboarding.GoalForm
import com.waterbuddy.onboarding.OnboardingViewModel

/** The sign-up answers that set the daily goal, and the goal itself. */
@Composable
fun GoalEditScreen(onBack: () -> Unit, viewModel: OnboardingViewModel = hiltViewModel()) {
    val draft by viewModel.draft.collectAsStateWithLifecycle()
    EditScaffold("Daily goal", onBack, onSave = { viewModel.finish(onBack) }) { GoalForm(draft, viewModel::edit) }
}

/** Change wake-up time, bedtime and glass size after onboarding, and the reminder sound (saved as it changes). */
@Composable
fun RemindersEditScreen(onBack: () -> Unit, viewModel: OnboardingViewModel = hiltViewModel()) {
    val draft by viewModel.draft.collectAsStateWithLifecycle()
    EditScaffold("Reminders", onBack, onSave = { viewModel.finish(onBack) }, after = { ReminderSoundSection() }) { DayForm(draft, viewModel::edit) }
}

@Composable
private fun EditScaffold(
    title: String,
    onBack: () -> Unit,
    onSave: () -> Unit,
    after: (@Composable ColumnScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back") }
            Text(title, style = MaterialTheme.typography.headlineSmall)
        }
        content()
        PrimaryButton("Save", onClick = onSave, modifier = Modifier.fillMaxWidth())
        after?.invoke(this)
    }
}
