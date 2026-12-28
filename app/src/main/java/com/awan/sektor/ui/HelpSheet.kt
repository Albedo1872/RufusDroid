package com.awan.sektor.ui

import com.awan.sektor.R
import androidx.compose.ui.res.stringResource
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

enum class HelpTopic(val shortLabel: String) {
    ISO_DD("ISO / DD"),
    WINDOWS_ISO("ISO Windows"),
    VENTOY("Ventoy"),
    FORMAT("Format & Wipe"),
    FILE_MANAGER("File Manager"),
    BOOT_PC("Boot dari PC"),
    USB_TIPS("Tips & USB")
}

private data class HelpOption(
    val title: String,
    val description: String
)

private data class HelpFaq(
    val question: String,
    val answer: String
)

private data class HelpGuide(
    val title: String,
    val summary: String,
    val subtitleNote: String? = null,
    val tokenNote: String? = null,
    val steps: List<String> = emptyList(),
    val important: List<String> = emptyList(),
    val options: List<HelpOption> = emptyList(),
    val faqs: List<HelpFaq> = emptyList(),
    val showBootGuide: Boolean = false
)

@Composable
private fun bootPcFaqs(): List<HelpFaq> = listOf(
    HelpFaq(stringResource(R.string.hg_boot_faq_1_q), stringResource(R.string.hg_boot_faq_1_a)),
    HelpFaq(stringResource(R.string.hg_boot_faq_2_q), stringResource(R.string.hg_boot_faq_2_a)),
    HelpFaq(stringResource(R.string.hg_boot_faq_3_q), stringResource(R.string.hg_boot_faq_3_a)),
    HelpFaq(stringResource(R.string.hg_boot_faq_4_q), stringResource(R.string.hg_boot_faq_4_a)),
    HelpFaq(stringResource(R.string.hg_boot_faq_5_q), stringResource(R.string.hg_boot_faq_5_a)),
    HelpFaq(stringResource(R.string.hg_boot_faq_6_q), stringResource(R.string.hg_boot_faq_6_a)),
    HelpFaq(stringResource(R.string.hg_boot_faq_7_q), stringResource(R.string.hg_boot_faq_7_a))
)

@Composable
private fun guideFor(topic: HelpTopic): HelpGuide = when (topic) {
    HelpTopic.ISO_DD -> HelpGuide(
        title = stringResource(R.string.hg_iso_title),
        summary = stringResource(R.string.hg_iso_summary),
        steps = listOf(
            stringResource(R.string.hg_iso_step_1),
            stringResource(R.string.hg_iso_step_2),
            stringResource(R.string.hg_iso_step_3),
            stringResource(R.string.hg_iso_step_4),
            stringResource(R.string.hg_iso_step_5)
        ),
        important = listOf(
            stringResource(R.string.hg_iso_imp_1),
            stringResource(R.string.hg_iso_imp_2),
            stringResource(R.string.hg_iso_imp_3),
            stringResource(R.string.hg_iso_imp_4)
        ),
        options = listOf(
            HelpOption(stringResource(R.string.hg_iso_opt_1_t), stringResource(R.string.hg_iso_opt_1_d)),
            HelpOption(stringResource(R.string.hg_iso_opt_2_t), stringResource(R.string.hg_iso_opt_2_d)),
            HelpOption(stringResource(R.string.hg_iso_opt_3_t), stringResource(R.string.hg_iso_opt_3_d)),
            HelpOption(stringResource(R.string.hg_iso_opt_4_t), stringResource(R.string.hg_iso_opt_4_d))
        ),
        faqs = listOf(
            HelpFaq(stringResource(R.string.hg_iso_faq_1_q), stringResource(R.string.hg_iso_faq_1_a)),
            HelpFaq(stringResource(R.string.hg_iso_faq_2_q), stringResource(R.string.hg_iso_faq_2_a))
        ),
        showBootGuide = true
    )

    HelpTopic.WINDOWS_ISO -> HelpGuide(
        title = stringResource(R.string.hg_win_title),
        summary = stringResource(R.string.hg_win_summary),
        subtitleNote = stringResource(R.string.hg_win_note),
        steps = listOf(
            stringResource(R.string.hg_win_step_1),
            stringResource(R.string.hg_win_step_2),
            stringResource(R.string.hg_win_step_3),
            stringResource(R.string.hg_win_step_4),
            stringResource(R.string.hg_win_step_5)
        ),
        important = listOf(
            stringResource(R.string.hg_win_imp_1),
            stringResource(R.string.hg_win_imp_2),
            stringResource(R.string.hg_win_imp_3),
            stringResource(R.string.hg_win_imp_4)
        ),
        options = listOf(
            HelpOption(stringResource(R.string.hg_win_opt_1_t), stringResource(R.string.hg_win_opt_1_d)),
            HelpOption(stringResource(R.string.hg_win_opt_2_t), stringResource(R.string.hg_win_opt_2_d)),
            HelpOption(stringResource(R.string.hg_win_opt_3_t), stringResource(R.string.hg_win_opt_3_d)),
            HelpOption(stringResource(R.string.hg_win_opt_4_t), stringResource(R.string.hg_win_opt_4_d)),
            HelpOption(stringResource(R.string.hg_win_opt_5_t), stringResource(R.string.hg_win_opt_5_d))
        ),
        faqs = listOf(
            HelpFaq(stringResource(R.string.hg_win_faq_1_q), stringResource(R.string.hg_win_faq_1_a)),
            HelpFaq(stringResource(R.string.hg_win_faq_2_q), stringResource(R.string.hg_win_faq_2_a))
        ),
        showBootGuide = true
    )

    HelpTopic.VENTOY -> HelpGuide(
        title = stringResource(R.string.hg_vtoy_title),
        summary = stringResource(R.string.hg_vtoy_summary),
        steps = listOf(
            stringResource(R.string.hg_vtoy_step_1),
            stringResource(R.string.hg_vtoy_step_2),
            stringResource(R.string.hg_vtoy_step_3),
            stringResource(R.string.hg_vtoy_step_4)
        ),
        important = listOf(
            stringResource(R.string.hg_vtoy_imp_1),
            stringResource(R.string.hg_vtoy_imp_2),
            stringResource(R.string.hg_vtoy_imp_3),
            stringResource(R.string.hg_vtoy_imp_4)
        ),
        options = listOf(
            HelpOption(stringResource(R.string.hg_vtoy_opt_1_t), stringResource(R.string.hg_vtoy_opt_1_d)),
            HelpOption(stringResource(R.string.hg_vtoy_opt_2_t), stringResource(R.string.hg_vtoy_opt_2_d)),
            HelpOption(stringResource(R.string.hg_vtoy_opt_3_t), stringResource(R.string.hg_vtoy_opt_3_d)),
            HelpOption(stringResource(R.string.hg_vtoy_opt_4_t), stringResource(R.string.hg_vtoy_opt_4_d)),
            HelpOption(stringResource(R.string.hg_vtoy_opt_5_t), stringResource(R.string.hg_vtoy_opt_5_d)),
            HelpOption(stringResource(R.string.hg_vtoy_opt_6_t), stringResource(R.string.hg_vtoy_opt_6_d)),
            HelpOption(stringResource(R.string.hg_vtoy_opt_7_t), stringResource(R.string.hg_vtoy_opt_7_d)),
            HelpOption(stringResource(R.string.hg_vtoy_opt_8_t), stringResource(R.string.hg_vtoy_opt_8_d)),
            HelpOption(stringResource(R.string.hg_vtoy_opt_9_t), stringResource(R.string.hg_vtoy_opt_9_d)),
            HelpOption(stringResource(R.string.hg_vtoy_opt_10_t), stringResource(R.string.hg_vtoy_opt_10_d))
        ),
        faqs = listOf(
            HelpFaq(stringResource(R.string.hg_vtoy_faq_1_q), stringResource(R.string.hg_vtoy_faq_1_a)),
            HelpFaq(stringResource(R.string.hg_vtoy_faq_2_q), stringResource(R.string.hg_vtoy_faq_2_a))
        ),
        showBootGuide = true
    )

    HelpTopic.FORMAT -> HelpGuide(
        title = stringResource(R.string.hg_fmt_title),
        summary = stringResource(R.string.hg_fmt_summary),
        steps = listOf(
            stringResource(R.string.hg_fmt_step_1),
            stringResource(R.string.hg_fmt_step_2),
            stringResource(R.string.hg_fmt_step_3),
            stringResource(R.string.hg_fmt_step_4)
        ),
        important = listOf(
            stringResource(R.string.hg_fmt_imp_1),
            stringResource(R.string.hg_fmt_imp_2),
            stringResource(R.string.hg_fmt_imp_3)
        ),
        options = listOf(
            HelpOption(stringResource(R.string.hg_fmt_opt_1_t), stringResource(R.string.hg_fmt_opt_1_d)),
            HelpOption(stringResource(R.string.hg_fmt_opt_2_t), stringResource(R.string.hg_fmt_opt_2_d)),
            HelpOption(stringResource(R.string.hg_fmt_opt_3_t), stringResource(R.string.hg_fmt_opt_3_d)),
            HelpOption(stringResource(R.string.hg_fmt_opt_4_t), stringResource(R.string.hg_fmt_opt_4_d)),
            HelpOption(stringResource(R.string.hg_fmt_opt_5_t), stringResource(R.string.hg_fmt_opt_5_d))
        ),
        faqs = listOf(
            HelpFaq(stringResource(R.string.hg_fmt_faq_1_q), stringResource(R.string.hg_fmt_faq_1_a))
        ),
        showBootGuide = false
    )

    HelpTopic.FILE_MANAGER -> HelpGuide(
        title = stringResource(R.string.hg_fm_title),
        summary = stringResource(R.string.hg_fm_summary),
        subtitleNote = stringResource(R.string.hg_fm_note),
        steps = listOf(
            stringResource(R.string.hg_fm_step_1),
            stringResource(R.string.hg_fm_step_2),
            stringResource(R.string.hg_fm_step_3),
            stringResource(R.string.hg_fm_step_4),
            stringResource(R.string.hg_fm_step_5),
            stringResource(R.string.hg_fm_step_6)
        ),
        important = listOf(
            stringResource(R.string.hg_fm_imp_1),
            stringResource(R.string.hg_fm_imp_2),
            stringResource(R.string.hg_fm_imp_3)
        ),
        options = listOf(
            HelpOption(stringResource(R.string.hg_fm_opt_1_t), stringResource(R.string.hg_fm_opt_1_d)),
            HelpOption(stringResource(R.string.hg_fm_opt_2_t), stringResource(R.string.hg_fm_opt_2_d)),
            HelpOption(stringResource(R.string.hg_fm_opt_3_t), stringResource(R.string.hg_fm_opt_3_d)),
            HelpOption(stringResource(R.string.hg_fm_opt_4_t), stringResource(R.string.hg_fm_opt_4_d)),
            HelpOption(stringResource(R.string.hg_fm_opt_5_t), stringResource(R.string.hg_fm_opt_5_d)),
            HelpOption(stringResource(R.string.hg_fm_opt_6_t), stringResource(R.string.hg_fm_opt_6_d)),
            HelpOption(stringResource(R.string.hg_fm_opt_7_t), stringResource(R.string.hg_fm_opt_7_d))
        ),
        faqs = listOf(
            HelpFaq(stringResource(R.string.hg_fm_faq_1_q), stringResource(R.string.hg_fm_faq_1_a)),
            HelpFaq(stringResource(R.string.hg_fm_faq_2_q), stringResource(R.string.hg_fm_faq_2_a))
        ),
        showBootGuide = false
    )

    HelpTopic.BOOT_PC -> HelpGuide(
        title = stringResource(R.string.hg_boot_title),
        summary = stringResource(R.string.hg_boot_summary),
        showBootGuide = true
    )

    HelpTopic.USB_TIPS -> HelpGuide(
        title = stringResource(R.string.hg_tips_title),
        summary = stringResource(R.string.hg_tips_summary),
        steps = listOf(
            stringResource(R.string.hg_tips_step_1),
            stringResource(R.string.hg_tips_step_2),
            stringResource(R.string.hg_tips_step_3)
        ),
        important = listOf(
            stringResource(R.string.hg_tips_imp_1),
            stringResource(R.string.hg_tips_imp_2)
        ),
        faqs = listOf(
            HelpFaq(stringResource(R.string.hg_tips_faq_1_q), stringResource(R.string.hg_tips_faq_1_a)),
            HelpFaq(stringResource(R.string.hg_tips_faq_2_q), stringResource(R.string.hg_tips_faq_2_a))
        ),
        showBootGuide = false
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContextualHelpSheet(
    topic: HelpTopic,
    onSelectTopic: (HelpTopic) -> Unit,
    onDismiss: () -> Unit
) {
    val glass = LocalSektorGlass.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scrollState = rememberScrollState()

    LaunchedEffect(topic) {
        scrollState.scrollTo(0)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        dragHandle = {
            BottomSheetDefaults.DragHandle(
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
            )
        }
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(scrollState)
                    .padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                AnimatedContent(
                    targetState = topic,
                    transitionSpec = { fadeIn(tween(160)).togetherWith(fadeOut(tween(120))) },
                    label = "helpGuideContent"
                ) { current ->
                    val guide = guideFor(current)
                    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        // 1. Header: circular info badge + title
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(glass.innerSurface)
                                    .border(1.dp, glass.divider, CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Info,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                            Text(
                                text = guide.title,
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }

                        // 2. Summary & optional secondary/token notes
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = guide.summary,
                                style = MaterialTheme.typography.bodyLarge,
                                lineHeight = 23.sp,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            guide.tokenNote?.let { note ->
                                Text(
                                    text = note,
                                    style = MaterialTheme.typography.bodyMedium,
                                    lineHeight = 20.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            guide.subtitleNote?.let { note ->
                                Text(
                                    text = note,
                                    style = MaterialTheme.typography.bodyMedium,
                                    lineHeight = 20.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        // 3. Cara menggunakannya (numbered steps card)
                        if (guide.steps.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                HelpSectionTitle(stringResource(R.string.help_sec_how_to))
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(16.dp),
                                    color = glass.innerSurface,
                                    border = BorderStroke(1.dp, glass.divider)
                                ) {
                                    Column(
                                        modifier = Modifier.padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        guide.steps.forEachIndexed { idx, step ->
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                                verticalAlignment = Alignment.Top
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(26.dp)
                                                        .clip(CircleShape)
                                                        .background(MaterialTheme.colorScheme.surfaceVariant),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Text(
                                                        text = "${idx + 1}",
                                                        style = MaterialTheme.typography.labelMedium,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = MaterialTheme.colorScheme.onSurface
                                                    )
                                                }
                                                Text(
                                                    text = step,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    lineHeight = 20.sp,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    modifier = Modifier.weight(1f)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // 4. Penting (amber-bordered warning card)
                        if (guide.important.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                HelpSectionTitle(stringResource(R.string.help_sec_important))
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(16.dp),
                                    color = glass.statusWarningBg,
                                    border = BorderStroke(1.dp, glass.statusWarning.copy(alpha = 0.7f))
                                ) {
                                    Column(
                                        modifier = Modifier.padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        guide.important.forEach { warn ->
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                                verticalAlignment = Alignment.Top
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Warning,
                                                    contentDescription = null,
                                                    tint = glass.statusWarning,
                                                    modifier = Modifier
                                                        .padding(top = 1.dp)
                                                        .size(18.dp)
                                                )
                                                Text(
                                                    text = warn,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    lineHeight = 20.sp,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    modifier = Modifier.weight(1f)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // 5. Tombol dan opsi
                        if (guide.options.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                HelpSectionTitle(stringResource(R.string.help_sec_options))
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(16.dp),
                                    color = glass.innerSurface,
                                    border = BorderStroke(1.dp, glass.divider)
                                ) {
                                    Column(
                                        modifier = Modifier.padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(14.dp)
                                    ) {
                                        guide.options.forEach { opt ->
                                            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                                Text(
                                                    text = opt.title,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                                Text(
                                                    text = opt.description,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    lineHeight = 19.sp,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // 6. Pertanyaan umum (expandable accordion)
                        if (guide.faqs.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                HelpSectionTitle(stringResource(R.string.help_sec_faq))
                                HelpAccordionCard(
                                    key = "${current.name}_faq",
                                    items = guide.faqs
                                )
                            }
                        }

                        // 7. Menyalakan PC dari USB (inline expandable accordion)
                        if (guide.showBootGuide) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                if (current != HelpTopic.BOOT_PC) {
                                    HelpSectionTitle(stringResource(R.string.help_sec_boot_pc))
                                }
                                HelpAccordionCard(
                                    key = "${current.name}_boot",
                                    items = bootPcFaqs()
                                )
                            }
                        }
                    }
                }

                // 8. Quick topic switcher across all guides
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.help_other_topics),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        HelpTopic.entries.forEach { item ->
                            val selected = item == topic
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = if (selected) MaterialTheme.colorScheme.primaryContainer else glass.innerSurface,
                                border = BorderStroke(
                                    width = 1.dp,
                                    color = if (selected) MaterialTheme.colorScheme.primary else glass.divider
                                ),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .clickable { onSelectTopic(item) }
                            ) {
                                Text(
                                    text = item.localizedLabel(),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(4.dp))
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
            }

            // 9. Sticky bottom "MENGERTI" button
            HorizontalDivider(color = glass.divider)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 12.dp)
            ) {
                Surface(
                    onClick = onDismiss,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f),
                    border = BorderStroke(1.dp, glass.divider)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = stringResource(R.string.help_got_it),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 0.8.sp,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HelpSectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurface
    )
}

@Composable
private fun HelpAccordionCard(
    key: String,
    items: List<HelpFaq>
) {
    val glass = LocalSektorGlass.current
    var expandedIndices by remember(key) { mutableStateOf<Set<Int>>(emptySet()) }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = glass.innerSurface,
        border = BorderStroke(1.dp, glass.divider)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            items.forEachIndexed { idx, item ->
                val expanded = idx in expandedIndices
                val rotation by animateFloatAsState(
                    targetValue = if (expanded) 180f else 0f,
                    animationSpec = tween(180),
                    label = "faqChevron"
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            expandedIndices = if (expanded) {
                                expandedIndices - idx
                            } else {
                                expandedIndices + idx
                            }
                        }
                        .padding(horizontal = 14.dp, vertical = 13.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = item.question,
                            style = MaterialTheme.typography.bodyMedium,
                            lineHeight = 20.sp,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(
                            imageVector = Icons.Default.KeyboardArrowDown,
                            contentDescription = if (expanded) "Tutup" else "Buka",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .size(20.dp)
                                .rotate(rotation)
                        )
                    }
                    AnimatedVisibility(
                        visible = expanded,
                        enter = expandVertically(tween(180)) + fadeIn(tween(160)),
                        exit = shrinkVertically(tween(160)) + fadeOut(tween(120))
                    ) {
                        Text(
                            text = item.answer,
                            style = MaterialTheme.typography.bodySmall,
                            lineHeight = 19.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 8.dp, end = 24.dp)
                        )
                    }
                }
                if (idx < items.lastIndex) {
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 14.dp),
                        color = glass.divider
                    )
                }
            }
        }
    }
}
