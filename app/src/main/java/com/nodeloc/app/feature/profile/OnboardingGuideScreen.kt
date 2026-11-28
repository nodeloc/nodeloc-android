package com.nodeloc.app.feature.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Sparkles
import com.nodeloc.app.R
import com.nodeloc.app.ServiceLocator
import com.nodeloc.app.core.design.EmptyStateView
import com.nodeloc.app.core.design.Nocturne
import com.nodeloc.app.core.design.NodelocLoader
import com.nodeloc.app.core.design.PrimaryButton
import com.nodeloc.app.core.design.Space
import com.nodeloc.app.core.design.Type
import com.nodeloc.app.core.network.DiscourseConfig
import com.nodeloc.app.core.util.runCatchingCancellable
import com.nodeloc.app.feature.moderation.ModScaffold
import com.nodeloc.app.feature.nav.Navigator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class GuideState(val guide: ApiOnboarding? = null, val failed: Boolean = false)

/** 新人指引 (`GET /api/v1/me/onboarding`): the Bronze → Silver steps, each linking to where it is done. */
class OnboardingGuideViewModel : ViewModel() {
    private val api = OnboardingApi(ServiceLocator.get.client.api)
    private val _state = MutableStateFlow(GuideState())
    val state: StateFlow<GuideState> = _state.asStateFlow()

    fun load() {
        viewModelScope.launch {
            runCatchingCancellable { api.guide() }
                .onSuccess { _state.value = GuideState(guide = it) }
                // A refresh that fails keeps the guide already on screen.
                .onFailure { _state.value = _state.value.copy(failed = _state.value.guide == null) }
        }
    }
}

@Composable
fun OnboardingGuideScreen(navigator: Navigator) {
    val viewModel: OnboardingGuideViewModel = viewModel()
    val state by viewModel.state.collectAsState()
    val context = LocalContext.current

    // Every visit: steps get done elsewhere and the reader comes back to tick them off.
    LaunchedEffect(Unit) { viewModel.load() }

    ModScaffold(stringResource(R.string.sidebar_guide), navigator::back) {
        val guide = state.guide
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = Space.page, end = Space.page, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "subtitle") {
                Text(stringResource(R.string.guide_subtitle), style = Type.body(14), color = Nocturne.textSecondary)
            }
            when {
                guide != null -> {
                    item(key = "progress") { ProgressCard(guide) }
                    // Steps keep the server's order; a heading wherever the group changes.
                    guide.steps.groupBy { it.group.orEmpty() }.forEach { (group, steps) ->
                        if (group.isNotEmpty()) {
                            item(key = "g-$group") {
                                Text(
                                    groupTitle(group),
                                    style = Type.body(14),
                                    color = Nocturne.textSecondary,
                                    modifier = Modifier.padding(top = 4.dp),
                                )
                            }
                        }
                        items(steps, key = { it.key }) { step ->
                            StepCard(step) {
                                step.href?.let { href -> navigator.openUrl(context, DiscourseConfig.absoluteUrl(href) ?: href) }
                            }
                        }
                    }
                }
                state.failed -> item(key = "failed") {
                    EmptyStateView(
                        icon = Lucide.Sparkles,
                        title = stringResource(R.string.guide_failed),
                        retryLabel = stringResource(R.string.common_retry),
                        onRetry = viewModel::load,
                        modifier = Modifier.padding(top = 32.dp),
                    )
                }
                else -> item(key = "loading") {
                    Box(Modifier.fillMaxWidth().padding(top = 48.dp), contentAlignment = Alignment.Center) { NodelocLoader(height = 40.dp) }
                }
            }
        }
    }
}

@Composable
private fun groupTitle(key: String): String = when (key) {
    "account" -> stringResource(R.string.guide_group_account)
    "community" -> stringResource(R.string.guide_group_community)
    // The server says `interact`; iOS's code reads `participate`. Both, the same heading.
    "interact", "participate" -> stringResource(R.string.guide_group_participate)
    else -> key
}

@Composable
private fun ProgressCard(guide: ApiOnboarding) {
    val done = guide.done ?: guide.steps.count { it.done }
    val total = (guide.total ?: guide.steps.size).coerceAtLeast(1)
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Nocturne.surface).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.guide_progress, done, total), style = Type.body(15, FontWeight.Bold), color = Nocturne.text, modifier = Modifier.weight(1f))
            if (total > done) {
                Text(stringResource(R.string.guide_remaining, total - done), style = Type.body(13), color = Nocturne.textSecondary)
            }
        }
        LinearProgressIndicator(
            progress = { done.toFloat() / total },
            modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
            color = Nocturne.accent,
            trackColor = Nocturne.neutral400,
            drawStopIndicator = {},
        )
        Text(
            stringResource(R.string.guide_note, guide.waitDays ?: 3, guide.energy ?: 80),
            style = Type.body(13),
            color = Nocturne.textSecondary,
        )
    }
}

@Composable
private fun StepCard(step: ApiOnboardingStep, onGo: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .border(1.dp, if (step.done) Nocturne.divider else Nocturne.accent.copy(alpha = 0.5f), shape)
            .padding(14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(
            Modifier.size(30.dp).clip(CircleShape).background(if (step.done) Nocturne.accent else Nocturne.neutral400),
            contentAlignment = Alignment.Center,
        ) {
            if (step.done) Icon(Lucide.Check, null, tint = Nocturne.bg, modifier = Modifier.size(16.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(step.title ?: step.key, style = Type.body(16, FontWeight.Bold), color = Nocturne.text)
            val need = step.need
            if (need != null && need > 1) {
                Text("${minOf(step.count ?: 0, need)} / $need", style = Type.body(13), color = Nocturne.textSecondary)
            }
            step.energy?.takeIf { it > 0 }?.let {
                Text(
                    stringResource(R.string.guide_energy, it),
                    style = Type.body(12, FontWeight.SemiBold),
                    color = Nocturne.accent700,
                    modifier = Modifier.clip(CircleShape).background(Nocturne.accent100).padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
        }
        when {
            step.done -> Text(stringResource(R.string.guide_done), style = Type.body(14, FontWeight.SemiBold), color = Nocturne.accent)
            step.href != null -> PrimaryButton(stringResource(R.string.guide_go), compact = true, onClick = onGo)
        }
    }
}
