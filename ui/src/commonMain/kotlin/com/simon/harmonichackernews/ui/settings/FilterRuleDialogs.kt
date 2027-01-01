@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.simon.harmonichackernews.ui.settings

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.simon.harmonichackernews.resources.*
import com.simon.harmonichackernews.settings.DomainFilterHostPolicy
import com.simon.harmonichackernews.settings.DomainFilterRule
import com.simon.harmonichackernews.settings.TitleFilterMatchMode
import com.simon.harmonichackernews.settings.TitleFilterRule
import com.simon.harmonichackernews.ui.common.harmonicTextFieldColors
import com.simon.harmonichackernews.ui.common.Button
import com.simon.harmonichackernews.ui.common.PlatformDisableDialogWindowAnimations
import com.simon.harmonichackernews.ui.theme.AppUiFontFamily
import org.jetbrains.compose.resources.painterResource

@Composable
fun TitleFilterRulesDialog(
    initialRules: List<TitleFilterRule>,
    onRulesChanged: (List<TitleFilterRule>) -> Unit,
    onDismiss: () -> Unit,
    editable: Boolean = true,
) {
    FilterRulesDialog(
        title = "Filter by story title",
        description = "Hide stories whose titles match any of these rules. Tap a rule to edit its matching mode.",
        emptyMessage = "No story title rules",
        initialRules = initialRules,
        keyOf = { "${it.mode}:${it.text.lowercase()}" },
        titleOf = TitleFilterRule::text,
        modeOf = { it.mode.label },
        editable = editable,
        onRulesChanged = onRulesChanged,
        onDismiss = onDismiss,
        editor = { rule, save, dismiss, duplicate -> TitleFilterRuleEditor(rule, save, dismiss, duplicate) },
    )
}

@Composable
fun DomainFilterRulesDialog(
    initialRules: List<DomainFilterRule>,
    onRulesChanged: (List<DomainFilterRule>) -> Unit,
    onDismiss: () -> Unit,
    editable: Boolean = true,
) {
    FilterRulesDialog(
        title = "Filter by domain",
        description = "Hide stories from matching hosts. Each rule can include subdomains.",
        emptyMessage = "No domain rules",
        initialRules = initialRules,
        keyOf = { "${it.legacyContainsText}:${it.includeSubdomains}:${it.domain}" },
        titleOf = DomainFilterRule::domain,
        modeOf = { rule ->
            when {
                rule.legacyContainsText -> "Contains text · previous behavior"
                DomainFilterHostPolicy.isIpv4(rule.domain) -> "Exact IPv4 address"
                rule.includeSubdomains -> "Hostname and subdomains"
                else -> "Exact hostname"
            }
        },
        editable = editable,
        onRulesChanged = onRulesChanged,
        onDismiss = onDismiss,
        editor = { rule, save, dismiss, duplicate -> DomainFilterRuleEditor(rule, save, dismiss, duplicate) },
    )
}

internal data class FilterRuleRow(val key: String, val title: String, val mode: String)

private val TitleFilterMatchMode.label: String
    get() = when (this) {
        TitleFilterMatchMode.WORDS_PHRASE -> "Words / phrase"
        TitleFilterMatchMode.CONTAINS_TEXT -> "Contains text"
    }

@Composable
private fun <T : Any> FilterRulesDialog(
    title: String,
    description: String,
    emptyMessage: String,
    initialRules: List<T>,
    keyOf: (T) -> String,
    titleOf: (T) -> String,
    modeOf: (T) -> String,
    editable: Boolean,
    onRulesChanged: (List<T>) -> Unit,
    onDismiss: () -> Unit,
    editor: @Composable (T?, (T) -> Unit, () -> Unit, (T) -> Boolean) -> Unit,
) {
    var rules by remember(initialRules) { mutableStateOf(initialRules.distinctBy(keyOf)) }
    var editingKey by rememberSaveable { mutableStateOf<String?>(null) }
    var adding by rememberSaveable { mutableStateOf(false) }
    fun update(updated: List<T>) {
        rules = updated.distinctBy(keyOf)
        onRulesChanged(rules)
    }
    fun dismissEditor() {
        adding = false
        editingKey = null
    }
    SettingsAlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("filter-rules-dialog"),
        title = { SettingsDialogTitle(title) },
        scrollableContent = true,
        compactSpacing = true,
        text = {
            FilterRuleListContent(
                description, rules.map { FilterRuleRow(keyOf(it), titleOf(it), modeOf(it)) },
                emptyMessage, editable,
                onAdd = {
                    editingKey = null
                    adding = true
                },
                onEdit = { key ->
                    if (rules.any { keyOf(it) == key }) {
                        adding = false
                        editingKey = key
                    }
                },
                onRemove = { key -> update(rules.filterNot { keyOf(it) == key }) },
            )
        },
        confirmButton = { SettingsDialogTextButton(onClick = onDismiss) { Text("Done") } },
        foreground = {
            val key = editingKey
            val original = if (key == null) null else rules.firstOrNull { keyOf(it) == key }
            if (editable && (adding || original != null)) {
                // Saving waits for the keyboard to close. Resolve the same row in the latest list.
                val duplicate: (T) -> Boolean = { candidate ->
                    val id = keyOf(candidate)
                    id != key && rules.any { keyOf(it) == id }
                }
                val save by rememberUpdatedState<(T) -> Unit> save@{ rule ->
                    if (duplicate(rule)) {
                        dismissEditor()
                        return@save
                    }
                    if (key == null) {
                        update(rules + rule)
                    } else {
                        val index = rules.indexOfFirst { keyOf(it) == key }
                        if (index >= 0) update(rules.toMutableList().apply { set(index, rule) })
                    }
                    dismissEditor()
                }
                editor(original, { save(it) }, ::dismissEditor, duplicate)
            }
        },
    )
}

@Composable
internal fun FilterRuleListContent(
    description: String,
    rows: List<FilterRuleRow>,
    emptyMessage: String,
    editable: Boolean,
    onAdd: () -> Unit,
    onEdit: (String) -> Unit,
    onRemove: (String) -> Unit,
) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).testTag("filter-rule-list-content")) {
        if (!editable) Text(
            "These saved rules use an unsupported or damaged format. They are inactive, and their data has been kept unchanged. A newer version of Harmonic may be needed to read them.",
            fontFamily = AppUiFontFamily, fontSize = 14.sp, lineHeight = 20.sp,
            color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp, bottom = 12.dp),
        )
        Text(description, fontFamily = AppUiFontFamily, fontSize = 14.sp, lineHeight = 20.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp, bottom = 12.dp))
        Button(onClick = onAdd, enabled = editable, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Icon(painterResource(Res.drawable.ic_add), null, Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text("Add rule", fontFamily = AppUiFontFamily)
        }
        LazyColumn(
            // The shared card animates this natural height, including wrapped mode labels.
            Modifier.fillMaxWidth().testTag("filter-rules-list").padding(top = 8.dp).heightIn(max = 380.dp),
        ) {
            if (rows.isEmpty()) item {
                Box(Modifier.fillMaxWidth().heightIn(min = 40.dp).padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                    Text(if (editable) emptyMessage else "Saved rules unavailable", color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontFamily = AppUiFontFamily, fontSize = 15.sp)
                }
            }
            items(rows, key = FilterRuleRow::key) { row ->
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 56.dp)
                        // A disappearing item's retained layer would keep the wrap-content
                        // viewport tall; the list's size animation owns the removal instead.
                        .animateItem(tween(160), tween(280, easing = FastOutSlowInEasing), fadeOutSpec = null)
                        .clickable(enabled = editable) { onEdit(row.key) }.padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(row.title, fontFamily = AppUiFontFamily, fontSize = 16.sp, lineHeight = 20.sp,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(row.mode, fontFamily = AppUiFontFamily, fontSize = 13.sp, lineHeight = 16.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
                    }
                    IconButton(onClick = { onEdit(row.key) }, enabled = editable, modifier = Modifier.size(48.dp)) {
                        Icon(painterResource(Res.drawable.ic_edit), "Edit ${row.title}")
                    }
                    IconButton(onClick = { onRemove(row.key) }, enabled = editable, modifier = Modifier.size(48.dp)) {
                        Icon(painterResource(Res.drawable.ic_close), "Remove ${row.title}")
                    }
                }
            }
        }
    }
}

@Composable
fun TitleFilterRuleEditor(
    initialRule: TitleFilterRule? = null,
    onSave: (TitleFilterRule) -> Unit,
    onDismiss: () -> Unit,
    isDuplicate: (TitleFilterRule) -> Boolean = { false },
) {
    val fieldState = key(initialRule) { rememberTextFieldState(initialRule?.text.orEmpty()) }
    val text = fieldState.text.toString()
    var modeValue by rememberSaveable(initialRule) {
        mutableStateOf((initialRule?.mode ?: TitleFilterMatchMode.WORDS_PHRASE).storedValue)
    }
    val mode = TitleFilterMatchMode.entries.firstOrNull { it.storedValue == modeValue }
        ?: TitleFilterMatchMode.WORDS_PHRASE
    val focus = remember { FocusRequester() }
    val dismissal = remember { SettingsDialogDismissState() }
    val rule = remember(text, mode) { TitleFilterRule(text.trim(), mode) }
    val alreadySaved = rule.text.isNotBlank() && isDuplicate(rule)
    fun dismiss() = dismissal.request(onDismiss)
    fun save() {
        if (rule.text.isNotBlank() && !alreadySaved && !dismissal.isClosing) dismissal.request { onSave(rule) }
    }
    SettingsAlertDialog(
        onDismissRequest = ::dismiss,
        modifier = Modifier.testTag("title-filter-rule-editor"),
        title = { SettingsDialogTitle("Title filter") },
        scrollableContent = true,
        compactSpacing = true,
        text = {
            PlatformDisableDialogWindowAnimations()
            CompleteSettingsDialogDismissal(dismissal)
            RequestSettingsDialogFocus(focus, enabled = !dismissal.isClosing)
            TitleFilterRuleEditorContent(
                fieldState = fieldState, mode = mode,
                onModeChanged = { modeValue = it.storedValue }, enabled = !dismissal.isClosing,
                focusRequester = focus, onSave = ::save, alreadySaved = alreadySaved,
            )
        },
        dismissButton = {
            androidx.compose.material3.TextButton(
                contentPadding = PaddingValues(horizontal = 8.dp),
                onClick = ::dismiss, enabled = !dismissal.isClosing,
            ) { Text("Cancel") }
        },
        confirmButton = {
            androidx.compose.material3.TextButton(
                contentPadding = PaddingValues(horizontal = 8.dp),
                onClick = ::save, enabled = rule.text.isNotBlank() && !alreadySaved && !dismissal.isClosing,
            ) { Text("Save rule") }
        },
    )
}

@Composable
fun DomainFilterRuleEditor(
    initialRule: DomainFilterRule? = null,
    onSave: (DomainFilterRule) -> Unit,
    onDismiss: () -> Unit,
    isDuplicate: (DomainFilterRule) -> Boolean = { false },
) {
    var text by rememberSaveable(initialRule) { mutableStateOf(initialRule?.domain.orEmpty()) }
    var includeSubdomains by rememberSaveable(initialRule) { mutableStateOf(initialRule?.includeSubdomains ?: true) }
    val host = remember(text) { DomainFilterHostPolicy.normalize(text) }
    val isIpAddress = host?.let(DomainFilterHostPolicy::isIpv4) == true
    val rule = remember(host, includeSubdomains) { host?.let { DomainFilterRule(it, includeSubdomains && !isIpAddress) } }
    val focus = remember { FocusRequester() }
    val dismissal = remember { SettingsDialogDismissState() }
    val alreadySaved = rule != null && isDuplicate(rule)
    fun dismiss() = dismissal.request(onDismiss)
    fun save() {
        if (rule != null && !alreadySaved && !dismissal.isClosing) dismissal.request { onSave(rule) }
    }
    SettingsAlertDialog(
        animateResize = false,
        onDismissRequest = ::dismiss,
        modifier = Modifier.testTag("domain-filter-rule-editor"),
        title = { SettingsDialogTitle("Domain filter") },
        scrollableContent = true,
        compactSpacing = true,
        text = {
            PlatformDisableDialogWindowAnimations()
            CompleteSettingsDialogDismissal(dismissal)
            RequestSettingsDialogFocus(focus, enabled = !dismissal.isClosing)
            DomainFilterRuleEditorContent(
                text = text, host = host, rule = rule, includeSubdomains = includeSubdomains,
                legacyRule = initialRule?.legacyContainsText == true,
                onTextChanged = { text = it }, onIncludeSubdomainsChanged = { includeSubdomains = it },
                enabled = !dismissal.isClosing, focusRequester = focus, onSave = ::save, alreadySaved = alreadySaved,
            )
        },
        dismissButton = { SettingsDialogTextButton(onClick = ::dismiss, enabled = !dismissal.isClosing) { Text("Cancel") } },
        confirmButton = {
            SettingsDialogTextButton(onClick = ::save, enabled = rule != null && !alreadySaved && !dismissal.isClosing) { Text("Save rule") }
        },
    )
}

@Composable
internal fun TitleFilterRuleEditorContent(
    fieldState: TextFieldState,
    mode: TitleFilterMatchMode,
    onModeChanged: (TitleFilterMatchMode) -> Unit,
    enabled: Boolean,
    focusRequester: FocusRequester,
    onSave: () -> Unit,
    alreadySaved: Boolean = false,
) {
    val text = fieldState.text.toString()
    val rule = remember(text, mode) { TitleFilterRule(text.trim(), mode) }
    val examples = remember(rule) { titleFilterPreviewExamples(rule) }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val tight = maxHeight < 249.dp * LocalDensity.current.fontScale
        val inlineHint = maxHeight < 80.dp
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(vertical = if (inlineHint) 0.dp else 4.dp).testTag("title-filter-rule-content"),
            verticalArrangement = Arrangement.spacedBy(if (tight) 5.dp else 12.dp)) {
            TextField(
                state = fieldState,
                enabled = enabled,
                modifier = Modifier.fillMaxWidth().heightIn(min = if (inlineHint) 48.dp else 64.dp)
                    .focusRequester(focusRequester).testTag("title-filter-rule-input")
                    .semantics { contentDescription = "Word or phrase" },
                shape = TextFieldDefaults.roundedShape,
                colors = harmonicTextFieldColors(),
                isError = alreadySaved,
                label = if (inlineHint && !alreadySaved) null else { { Text(if (alreadySaved) "This rule already exists" else "Word or phrase") } },
                placeholder = if (inlineHint) { { Text("Word or phrase") } } else null,
                contentPadding = if (inlineHint) PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                    else TextFieldDefaults.contentPaddingWithLabel(),
                textStyle = TextStyle(color = MaterialTheme.colorScheme.onSurface, fontSize = 16.sp,
                    lineHeight = 24.sp, fontFamily = AppUiFontFamily),
                lineLimits = TextFieldLineLimits.SingleLine,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                onKeyboardAction = { onSave() },
            )
            Column {
                if (!tight) Text("Match", fontFamily = AppUiFontFamily, fontWeight = FontWeight.Medium)
                SegmentedSetting(
                    options = TitleFilterMatchMode.entries.map { it to it.label },
                    selected = mode,
                    enabled = enabled,
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentPadding = PaddingValues(top = 4.dp),
                    onSelected = onModeChanged,
                )
            }
            RulePreview(examples, if (text.isBlank()) "Type a rule to see how it matches." else null, rule.text)
        }
    }
}

@Composable
internal fun DomainFilterRuleEditorContent(
    text: String,
    host: String?,
    rule: DomainFilterRule?,
    includeSubdomains: Boolean,
    legacyRule: Boolean,
    onTextChanged: (String) -> Unit,
    onIncludeSubdomainsChanged: (Boolean) -> Unit,
    enabled: Boolean,
    focusRequester: FocusRequester,
    onSave: () -> Unit,
    alreadySaved: Boolean = false,
) {
    var customTest by rememberSaveable { mutableStateOf(false) }
    var testDomain by rememberSaveable { mutableStateOf("") }
    val isIpAddress = host?.let(DomainFilterHostPolicy::isIpv4) == true
    val examples = remember(rule) { domainFilterPreviewExamples(rule) }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 4.dp).testTag("domain-filter-rule-content"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        TextField(
            value = text, onValueChange = { if (enabled) onTextChanged(it) },
            modifier = Modifier.fillMaxWidth().focusRequester(focusRequester).testTag("domain-filter-rule-input"),
            label = { Text(if (alreadySaved) "This rule already exists" else "Domain or URL") },
            singleLine = true, isError = alreadySaved || (text.isNotBlank() && host == null),
            shape = TextFieldDefaults.roundedShape,
            colors = harmonicTextFieldColors(),
            supportingText = if (text.isNotBlank()) {
                {
                    if (host == null) Text("Enter a valid domain or http(s) URL without login details.")
                    else Row {
                        Text("Hostname: ")
                        Text(host, modifier = Modifier.weight(1f).testTag("normalized-filter-host"))
                    }
                }
            } else null,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { onSave() }),
        )
        AnimatedContent(
            targetState = isIpAddress,
            transitionSpec = {
                (fadeIn(tween(130, 55)) togetherWith fadeOut(tween(85)))
                    .using(SizeTransform { _, _ -> tween(185) })
            },
            label = "Subdomain eligibility",
        ) { ip ->
            Row(Modifier.fillMaxWidth().then(if (ip) Modifier else
                Modifier.heightIn(min = 48.dp).toggleable(value = includeSubdomains, enabled = enabled && !isIpAddress,
                    role = Role.Switch, onValueChange = onIncludeSubdomainsChanged)),
                verticalAlignment = Alignment.CenterVertically) {
                Text(if (ip) "Exact IPv4 address" else "Include subdomains", fontFamily = AppUiFontFamily, fontSize = 16.sp, lineHeight = 21.sp,
                    modifier = Modifier.weight(1f).padding(end = 8.dp))
                if (!ip) Switch(checked = includeSubdomains, onCheckedChange = null,
                    enabled = enabled && !isIpAddress,
                    modifier = Modifier.sizeIn(minWidth = 52.dp, minHeight = 48.dp).testTag("include-filter-subdomains"))
            }
        }
        if (legacyRule) Text(
            "This saved rule uses the previous contains-text matching. Saving replaces it with the hostname rule shown here.",
            fontFamily = AppUiFontFamily, fontSize = 13.sp, lineHeight = 18.sp, color = MaterialTheme.colorScheme.tertiary,
        )
        val testFocus = remember { FocusRequester() }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SegmentedSetting(
                options = listOf(false to "Examples", true to "Test a URL"),
                selected = customTest,
                enabled = enabled,
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentPadding = PaddingValues(top = 0.dp),
                onSelected = { testing ->
                    if (customTest && !testing) focusRequester.requestFocus()
                    customTest = testing
                },
            )
            AnimatedContent(
                targetState = customTest,
                modifier = Modifier.fillMaxWidth().heightIn(min = 144.dp),
                transitionSpec = {
                    (fadeIn(tween(135, 65)) togetherWith fadeOut(tween(90))).using(null)
                },
                label = "Test a URL",
            ) { testing ->
                if (testing) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        TextField(value = testDomain, onValueChange = { testDomain = it },
                            shape = TextFieldDefaults.roundedShape, colors = harmonicTextFieldColors(),
                            modifier = Modifier.fillMaxWidth().focusRequester(testFocus).testTag("domain-filter-custom-test"),
                            label = { Text("Domain or URL to test") }, singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false))
                        val checked = DomainFilterHostPolicy.normalize(testDomain)
                        AnimatedContent(
                            targetState = when {
                                rule == null -> 0
                                testDomain.isBlank() -> 1
                                checked == null -> 2
                                else -> 3
                            },
                            transitionSpec = { (fadeIn(tween(120, 45)) togetherWith fadeOut(tween(75))).using(null) },
                            label = "Test URL status",
                        ) { status ->
                            when (status) {
                                0 -> SettingsDialogBodyText("Enter a valid rule above to check a URL.")
                                1 -> SettingsDialogBodyText("Check whether this rule would hide a link.")
                                2 -> Text("Enter a valid domain or URL.", color = MaterialTheme.colorScheme.error)
                                else -> if (checked != null && rule != null) RulePreviewResult(checked, rule.matchesHost(checked))
                            }
                        }
                        LaunchedEffect(Unit) { if (enabled && customTest) testFocus.requestFocus() }
                    }
                } else RulePreview(examples, if (rule == null) "Enter a valid hostname to see how it matches." else null,
                    showTitle = false)
            }
        }
    }
}

internal data class FilterPreviewExample(val text: String, val hidden: Boolean)

internal fun titleFilterPreviewExamples(rule: TitleFilterRule): List<FilterPreviewExample> {
    if (rule.text.isBlank()) return emptyList()
    val text = rule.text.trim()
    val examples = if (text.equals("AI", ignoreCase = true)) {
        listOf("AI tools for researchers", "A better office chair", "A quiet room")
    } else {
        val nonMatch = listOf("A different topic", "12345").first { !rule.matches(it) }
        listOf("A story about $text", "Before${text}after", nonMatch)
    }
    return examples.map { FilterPreviewExample(it, rule.matches(it)) }
}

internal fun domainFilterPreviewExamples(rule: DomainFilterRule?): List<FilterPreviewExample> {
    if (rule == null) return emptyList()
    val host = rule.domain
    val samples = when {
        DomainFilterHostPolicy.isIpv4(host) -> listOf(
            host, if (host == "192.0.2.1") "192.0.2.2" else "192.0.2.1",
        )
        host.startsWith("www.") && '.' in host.substringAfter('.') -> listOf(
            host, host.substringAfter('.'), "news.$host",
        )
        else -> listOf(host, "news.$host", "not$host")
    }
    return samples.map { FilterPreviewExample(it, rule.matchesHost(it)) }
}

@Composable
private fun RulePreview(examples: List<FilterPreviewExample>, emptyMessage: String?, match: String? = null, showTitle: Boolean = true) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (showTitle) Text("Preview", fontFamily = AppUiFontFamily, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        Surface(color = MaterialTheme.colorScheme.surfaceContainerHighest, shape = RoundedCornerShape(16.dp)) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                if (emptyMessage != null) Text(emptyMessage, Modifier.padding(vertical = 14.dp),
                    fontFamily = AppUiFontFamily, fontSize = 13.sp, lineHeight = 18.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                examples.forEachIndexed { index, example ->
                    if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    RulePreviewResult(example.text, example.hidden, match)
                }
            }
        }
    }
}

@Composable
private fun RulePreviewResult(text: String, hidden: Boolean, match: String? = null) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(vertical = 8.dp).semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically) {
        val tint = if (hidden) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
        Icon(painterResource(if (hidden) Res.drawable.ic_visibility_off else Res.drawable.ic_visibility), null,
            Modifier.padding(end = 10.dp).size(20.dp), tint = tint)
        val marked = buildAnnotatedString {
            append(text)
            if (hidden && !match.isNullOrEmpty()) {
                val index = text.indexOf(match, ignoreCase = true)
                if (index >= 0) addStyle(SpanStyle(
                    background = MaterialTheme.colorScheme.primaryContainer,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    fontWeight = FontWeight.Bold,
                ), index, index + match.length)
            }
        }
        Text(marked, fontFamily = AppUiFontFamily, fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.weight(1f))
        Text(if (hidden) "Hidden" else "Visible", fontFamily = AppUiFontFamily, fontSize = 12.sp, lineHeight = 17.sp,
            fontWeight = FontWeight.Medium, color = tint, modifier = Modifier.padding(start = 8.dp))
    }
}
