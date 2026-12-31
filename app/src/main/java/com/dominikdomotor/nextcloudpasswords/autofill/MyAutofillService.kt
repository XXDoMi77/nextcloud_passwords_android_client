package com.dominikdomotor.nextcloudpasswords.autofill

import android.annotation.SuppressLint
import com.dominikdomotor.nextcloudpasswords.data.PasswordUrls
import android.app.PendingIntent
import android.app.assist.AssistStructure
import android.app.assist.AssistStructure.ViewNode
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.os.Build
import android.os.CancellationSignal
import android.os.SystemClock
import android.service.autofill.AutofillService
import android.service.autofill.FillCallback
import android.service.autofill.FillRequest
import android.service.autofill.FillResponse
import android.service.autofill.Dataset
import android.service.autofill.InlinePresentation
import android.service.autofill.SaveCallback
import android.service.autofill.SaveInfo
import android.service.autofill.SaveRequest
import android.net.Uri
import android.view.autofill.AutofillId
import android.view.inputmethod.InlineSuggestionsRequest
import android.widget.RemoteViews
import androidx.annotation.DrawableRes
import androidx.autofill.inline.UiVersions
import androidx.core.content.ContextCompat
import androidx.autofill.inline.v1.InlineSuggestionUi
import com.dominikdomotor.nextcloudpasswords.GF
import com.dominikdomotor.nextcloudpasswords.R as AppR
import com.dominikdomotor.nextcloudpasswords.activities.OverviewActivity
import com.dominikdomotor.nextcloudpasswords.activities.SavePasswordActivity
import com.dominikdomotor.nextcloudpasswords.data.AutofillSaveDraft
import com.dominikdomotor.nextcloudpasswords.autofill.debug.AutofillCapture
import com.dominikdomotor.nextcloudpasswords.autofill.debug.AutofillCaptureStore
import com.dominikdomotor.nextcloudpasswords.dataclasses.AppLockKind
import com.dominikdomotor.nextcloudpasswords.dataclasses.passwords.Password
import com.dominikdomotor.nextcloudpasswords.managers.FaviconStore
import com.dominikdomotor.nextcloudpasswords.managers.StorageManager
import com.dominikdomotor.nextcloudpasswords.ui.PasswordStatus
import com.dominikdomotor.nextcloudpasswords.ui.theme.PaletteGenerator
import com.dominikdomotor.nextcloudpasswords.ui.theme.ThemeApplier
import com.dominikdomotor.nextcloudpasswords.ui.theme.ThemeCache
import dagger.hilt.android.AndroidEntryPoint
import jakarta.inject.Inject

@AndroidEntryPoint
class MyAutofillService : AutofillService() {
    @Inject lateinit var storageManager: StorageManager
    @Inject lateinit var linkStore: AutofillLinkStore
    @Inject lateinit var faviconStore: FaviconStore
    @Inject lateinit var saveDraft: AutofillSaveDraft

    override fun onFillRequest(request: FillRequest, cancellationSignal: CancellationSignal, callback: FillCallback) {
        if (cancellationSignal.isCanceled) return
        try {
            // This service runs in its own process, so it needs an explicit read of what the main
            // process has written.
            val startedAt = SystemClock.elapsedRealtime()
            storageManager.reloadFromStorage()
            presentationColors = readPresentationColors()
            val loadedAt = SystemClock.elapsedRealtime()

            val fillContext = request.fillContexts.lastOrNull()
            val structure = fillContext?.structure
            if (structure == null || structure.activityComponent.packageName == packageName) {
                callback.onSuccess(null)
                return
            }

            val settings = storageManager.settings.value
            val requestingPackage = structure.activityComponent.packageName

            // Recorded before anything can reject the request: what matters is that Chrome asked at all, which is
            // what tells the settings screen the opt-in has been made and the walkthrough is no longer needed.
            if (requestingPackage in CHROME_PACKAGES && !settings.autofillSeenChrome) {
                storageManager.updateSettings { it.autofillSeenChrome = true }
            }
            if (requestingPackage in settings.autofillBlockedApps) {
                GF.println("Autofill: $requestingPackage is blocked by the user")
                callback.onSuccess(null)
                return
            }

            // Per-request, not per-service: fill requests can overlap, and instance fields let one
            // request's field ids leak into another's response.
            val fields =
                ParsedFields.from(
                    structure,
                    AutofillHintWords(settings.autofillUsernameWords, settings.autofillPasswordWords),
                )
            val fallbackId =
                (fillContext.focusedId ?: fields.focusedId)?.takeIf {
                    settings.autofillManualFallback && it in fields.unknownIds
                }
            val fillableIds = (fields.usernameIds + fields.passwordIds + listOfNotNull(fallbackId)).toList()
            val targetKey = AutofillTarget.keyFor(fields.webDomain, requestingPackage)
            val remembered = linkStore.linkFor(targetKey)
            val linkedPasswordId = remembered?.passwordId?.takeIf(String::isNotBlank)

            // Debug builds keep the structure so the inspector can show why a field was or was not recognised.
            // `enabled` is a compile time constant, so this and everything it reaches is gone from a release build.
            if (AutofillCaptureStore.enabled) {
                AutofillCaptureStore.write(
                    this,
                    AutofillCapture.from(structure, requestingPackage, fields.webDomain) { index ->
                        fields.verdicts[index]?.name
                    },
                )
            }
            GF.println(
                "Autofill: $requestingPackage domain=${fields.webDomain} " +
                    "username=${fields.usernameIds.size} password=${fields.passwordIds.size} " +
                    "unknown=${fields.unknownIds.size} fallback=${fallbackId != null} " +
                    "manualFallback=${settings.autofillManualFallback} " +
                    // The single-field rows target the focused field, so a request that arrives without one
                    // silently falls back to whatever was detected - which is the case worth spotting.
                    "focused=${fillContext.focusedId != null}/${fields.focusedId != null} " +
                    "linked=${linkedPasswordId != null}"
            )
            if (fillableIds.isEmpty() || cancellationSignal.isCanceled) {
                GF.println("Autofill: nothing fillable found, returning no datasets")
                callback.onSuccess(null)
                return
            }

            val applicationName = applicationName(structure)
            val inlineRequest =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && settings.inlineAutofillSuggestions) {
                    request.inlineSuggestionsRequest
                } else {
                    null
                }
            val matches =
                AutofillCredentialMatcher.matchingPasswords(
                        storageManager.passwords.value,
                        fields.webDomain,
                        applicationName,
                        linkedPasswordId,
                        settings.autofillMatchRelatedSites,
                        requestingPackage,
                    )
                    .take(MAX_CREDENTIAL_DATASETS)

            val response = FillResponse.Builder()
            // Offered only where there is a password to save. The username is optional: plenty of forms ask for
            // it on an earlier page, and a password alone is still worth keeping.
            if (fields.passwordIds.isNotEmpty()) {
                response.setSaveInfo(
                    SaveInfo.Builder(
                            SaveInfo.SAVE_DATA_TYPE_USERNAME or SaveInfo.SAVE_DATA_TYPE_PASSWORD,
                            fields.passwordIds.toTypedArray(),
                        )
                        .apply {
                            if (fields.usernameIds.isNotEmpty()) setOptionalIds(fields.usernameIds.toTypedArray())
                        }
                        .setFlags(SaveInfo.FLAG_SAVE_ON_ALL_VIEWS_INVISIBLE)
                        .build()
                )
            }
            // Three rows per entry where the form allows it: fill both, fill only the username, fill only the
            // password. A suggestion row has one click target, so a row per choice is the only way each choice can be
            // a single tap - and the single-field rows are what rescues a field this service classified wrongly.
            // One single-field dataset per fillable field, rather than one for whichever field happened to be
            // focused when the request arrived.
            //
            // A response is built once and then reused as the user moves between fields, and the platform shows only
            // the datasets that can fill whatever is focused now. Targeting just the field focused at request time
            // therefore worked on that field and silently dropped both rows on every other one - the user saw three
            // choices in one box and one in the next. Covering each field costs a few more datasets in the response,
            // none of which are ever shown together: the list stays three rows per entry wherever the cursor is.
            var inlineIndex = 0
            val fillBoth = getString(AppR.string.autofill_fill_both)
            matches.forEach { password ->
                val key = password.id.ifBlank { password.label.hashCode().toString() }
                if (fields.usernameIds.isNotEmpty() && fields.passwordIds.isNotEmpty()) {
                    response.addDataset(
                        credentialDataset(
                            password,
                            fields.usernameIds,
                            fields.passwordIds,
                            createPresentation(password.label, password.username, password, action = fillBoth),
                            createInlinePresentation(
                                password.label,
                                password.username,
                                inlineRequest,
                                inlineIndex++,
                                fillBoth,
                            ),
                            "credential-" + key,
                        )
                    )
                }
                // Whatever this service decided a field was, the user can put either value in it. That is the point
                // of these two: the case they exist for is a username box read as a password, and a row that obeys
                // the wrong verdict cannot correct it.
                //
                // They read like the entry's own row rather than naming their action, because naming it cost more than
                // it gave: two accounts on one site produced six rows of which four said the same thing, and none of
                // them said which account they belonged to. The username identifies the entry, and on the username row
                // it doubles as a preview of the value about to be pasted. What the row does is left to the corner
                // badge, and to the icon's content description, since a badge says nothing out loud.
                //
                // Built once and handed to every field's dataset rather than rebuilt inside the loop. A presentation
                // for a given entry and badge is identical whichever field it fills, and building one is not free: it
                // composites a bitmap and assembles a Slice. Sharing the instances is how widget code has always
                // pushed one RemoteViews to many widgets, and nothing here mutates them afterwards.
                val putUsername = getString(AppR.string.autofill_fill_username)
                val putPassword = getString(AppR.string.autofill_fill_password)
                // An entry with no username has nothing to be identified by, so there the action is still the best line.
                val usernameLine = password.username.ifBlank { putUsername }
                val passwordLine = password.username.ifBlank { putPassword }
                val usernameRow =
                    createPresentation(password.label, usernameLine, password, Badge.USERNAME, action = putUsername)
                val passwordRow =
                    createPresentation(password.label, passwordLine, password, Badge.PASSWORD, action = putPassword)
                val usernameChip =
                    createInlinePresentation(password.label, usernameLine, inlineRequest, inlineIndex, putUsername)
                val passwordChip =
                    createInlinePresentation(password.label, passwordLine, inlineRequest, inlineIndex + 1, putPassword)
                fillableIds.forEachIndexed { field, target ->
                    response.addDataset(
                        credentialDataset(
                            password,
                            listOf(target),
                            emptyList(),
                            usernameRow,
                            usernameChip,
                            "username-$key-$field",
                        )
                    )
                    response.addDataset(
                        credentialDataset(
                            password,
                            emptyList(),
                            listOf(target),
                            passwordRow,
                            passwordChip,
                            "password-$key-$field",
                        )
                    )
                }
                // Only one field's pair is ever on screen at once, so the inline slots they occupy are the same two
                // however many fields the form has.
                inlineIndex += 2
            }
            fillableIds.forEach { id ->
                response.addDataset(
                    createSearchDataset(
                        id,
                        fields,
                        inlineRequest,
                        matches.size,
                        targetKey,
                        // What the user typed here last time beats what this app can work out from a host name.
                        // A vault where nothing is named after the site it belongs to then only has to be searched
                        // once, which is the whole reason the picker exists.
                        remembered?.query?.takeIf(String::isNotBlank)
                            ?: AutofillSearchQuery.from(fields.webDomain, applicationName),
                    )
                )
            }
            // A form to fill can be a sign-up, a login never saved, or a second account on a site that already
            // has one: so the offer to make a login is there whether or not something matched, after the rest.
            if (fields.usernameIds.isNotEmpty() || fields.passwordIds.isNotEmpty()) {
                val typed = typedText(structure)
                val typedUsername = fields.usernameIds.firstNotNullOfOrNull { typed[it]?.takeIf(String::isNotBlank) }
                val label = labelFor(structure, fields)
                val address = addressFor(structure, fields)
                fillableIds.forEach { id ->
                    response.addDataset(
                        createLoginDataset(
                            id,
                            fields,
                            inlineRequest,
                            matches.size + 1,
                            label,
                            address,
                            typedUsername.orEmpty(),
                        )
                    )
                }
            }
            // A cold fill request has to start this process, build the graph and decrypt the whole stored document
            // before it can answer, and the popup does not appear until it does. Broken down so a slow one can be
            // blamed on the right part rather than guessed at.
            val builtAt = SystemClock.elapsedRealtime()
            GF.println(
                "Autofill: offering ${matches.size} credential(s) + search on ${fillableIds.size} field(s) " +
                    "in ${builtAt - startedAt}ms (decrypt ${loadedAt - startedAt}ms, " +
                    "parse+match+present ${builtAt - loadedAt}ms, favicons ${faviconStore.decodeCount})"
            )
            callback.onSuccess(response.build())
        } catch (e: Exception) {
            GF.println("Autofill: failed - ${e.javaClass.simpleName}: ${e.message}")
            callback.onFailure(getString(AppR.string.autofill_failed))
        }
    }

    /**
     * Hands what the user typed to the save screen.
     *
     * Nothing is stored from here. The values a form holds are a guess at what the user wants kept - the label is only
     * a domain, the username may be missing - so they go to the same editor "create password" uses, where they can be
     * read and corrected first. They travel in an encrypted file rather than in the intent, which would leave a
     * password sitting in the system's copy of it.
     */
    override fun onSaveRequest(request: SaveRequest, callback: SaveCallback) {
        val draft = runCatching { draftFrom(request) }.getOrNull()
        if (draft == null) {
            callback.onSuccess()
            return
        }
        saveDraft.park(draft)
        val intent = Intent(this, SavePasswordActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val pendingIntent =
            PendingIntent.getActivity(
                this,
                0,
                intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        callback.onSuccess(pendingIntent.intentSender)
    }

    /** The entry a finished form describes, or null when it holds no password. */
    private fun draftFrom(request: SaveRequest): Password? {
        val structure = request.fillContexts.lastOrNull()?.structure ?: return null
        storageManager.reloadFromStorage()
        val settings = storageManager.settings.value
        val fields =
            ParsedFields.from(
                structure,
                AutofillHintWords(settings.autofillUsernameWords, settings.autofillPasswordWords),
            )

        val typed = typedText(structure)

        // The last password field, because a form with two of them is a sign-up or a change, and the one that
        // counts is the one typed last.
        val password = fields.passwordIds.mapNotNull { typed[it] }.lastOrNull(String::isNotBlank) ?: return null
        val username = fields.usernameIds.mapNotNull { typed[it] }.firstOrNull(String::isNotBlank).orEmpty()
        // Nothing to save in either case. A browser that reports a masked field hands over the dots, not the password;
        // and a login this app already holds - filled a moment ago and offered back as an "update" by a browser that
        // reports the page leaving as a submission - would only be stored a second time.
        if (password.all { it in MASK_CHARACTERS }) return null
        if (storageManager.passwords.value.any { it.username == username && it.password == password }) return null
        return Password(
            label = labelFor(structure, fields),
            username = username,
            password = password,
            url = addressFor(structure, fields),
        )
    }

    /** What each text field of the form holds at this moment, by field. */
    private fun typedText(structure: AssistStructure): Map<AutofillId, String> {
        val typed = mutableMapOf<AutofillId, String>()
        fun collect(node: ViewNode?) {
            if (node == null) return
            val id = node.autofillId
            val value = node.autofillValue
            if (id != null && value != null && value.isText) typed[id] = value.textValue.toString()
            repeat(node.childCount) { collect(node.getChildAt(it)) }
        }
        repeat(structure.windowNodeCount) { collect(structure.getWindowNodeAt(it).rootViewNode) }
        return typed
    }

    /** What a new entry for this form is called: the site, or the app. */
    private fun labelFor(structure: AssistStructure, fields: ParsedFields): String =
        fields.webDomain?.takeIf(String::isNotBlank)?.removePrefix("www.") ?: applicationName(structure)

    /**
     * The address a new entry for this form gets.
     *
     * The page's own scheme where the browser reports one; its port is not reported at all. A login typed into an app
     * gets the app as its address; a browser that did not say which page it was on gets none, or the entry would be
     * offered on every page that browser is equally silent about.
     */
    private fun addressFor(structure: AssistStructure, fields: ParsedFields): String =
        fields.webDomain?.takeIf(String::isNotBlank)?.let { "${fields.webScheme ?: "https"}://$it" }
            ?: structure.activityComponent.packageName.takeUnless(::isBrowser)?.let(PasswordUrls::forApp).orEmpty()

    /**
     * The row that offers to create a login: signing up somewhere new, or a second account where one is known.
     *
     * It opens the create sheet with the site, its address, the username typed so far and a generated password, and
     * saving there fills the form.
     */
    private fun createLoginDataset(
        targetId: AutofillId,
        fields: ParsedFields,
        inlineRequest: InlineSuggestionsRequest?,
        inlineIndex: Int,
        label: String,
        address: String,
        typedUsername: String,
    ) =
        AutofillDatasetFactory.authenticationDataset(
            listOf(targetId),
            createPresentation(
                getString(AppR.string.autofill_create_login),
                label,
                icon = AppR.drawable.autofill_presentation_add_24,
                action = getString(AppR.string.autofill_create_login),
            ),
            createInlinePresentation(getString(AppR.string.autofill_create_login), label, inlineRequest, inlineIndex),
            PendingIntent.getActivity(
                    this,
                    0,
                    Intent(this, AutofillCreateActivity::class.java)
                        .putParcelableArrayListExtra(
                            AutofillCreateActivity.EXTRA_USERNAME_IDS,
                            ArrayList(fields.usernameIds),
                        )
                        .putParcelableArrayListExtra(
                            AutofillCreateActivity.EXTRA_PASSWORD_IDS,
                            ArrayList(fields.passwordIds),
                        )
                        .putExtra(AutofillCreateActivity.EXTRA_LABEL, label)
                        .putExtra(AutofillCreateActivity.EXTRA_URL, address)
                        .putExtra(AutofillCreateActivity.EXTRA_USERNAME, typedUsername),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
                )
                .intentSender,
        )

    /** The autofillable fields found in one assist structure. */
    private class ParsedFields(
        val usernameIds: Set<AutofillId>,
        val passwordIds: Set<AutofillId>,
        val unknownIds: Set<AutofillId>,
        val webDomain: String?,
        val webScheme: String? = null,
        /** Kept so the inspector can show the verdict the service actually reached, rather than a second guess at it. */
        val verdicts: Map<Int, AutofillFieldType> = emptyMap(),
        val autofillIds: Map<Int, AutofillId> = emptyMap(),
        /** The field reporting focus in the structure, which is not always the one the request names. */
        val focusedId: AutofillId? = null,
    ) {
        companion object {
            /**
             * Collects every candidate, then lets [AutofillFormAnalyzer] decide.
             *
             * Two passes rather than one: which field is the username depends on where the password is, so nothing can
             * be decided until the whole tree has been seen. `ViewNode.getLeft` is relative to the parent, so the walk
             * carries the running offset and each candidate ends up with an absolute rectangle - without that, two
             * fields under different parents cannot be compared, which is every field inside a browser.
             */
            fun from(structure: AssistStructure, words: AutofillHintWords): ParsedFields {
                val candidates = mutableListOf<AutofillFormAnalyzer.Candidate>()
                val idsByCandidate = mutableMapOf<Int, AutofillId>()
                var webDomain: String? = null
                var webScheme: String? = null
                var next = 0

                fun traverse(node: ViewNode?, originX: Int, originY: Int) {
                    if (node == null) return
                    val id = next++
                    AutofillFieldAnalyzer.candidate(node, id, words, originX, originY)?.let { candidate ->
                        candidates += candidate
                        node.autofillId?.let { idsByCandidate[id] = it }
                    }
                    node.webDomain?.takeIf(String::isNotBlank)?.let {
                        webDomain = it
                        webScheme = node.webScheme?.takeIf(String::isNotBlank)
                    }
                    val childX = originX + node.left
                    val childY = originY + node.top
                    repeat(node.childCount) { traverse(node.getChildAt(it), childX, childY) }
                }

                repeat(structure.windowNodeCount) { traverse(structure.getWindowNodeAt(it).rootViewNode, 0, 0) }

                val verdicts = AutofillFormAnalyzer.resolve(candidates)
                val usernameIds = linkedSetOf<AutofillId>()
                val passwordIds = linkedSetOf<AutofillId>()
                val unknownIds = linkedSetOf<AutofillId>()
                candidates.forEach { candidate ->
                    val autofillId = idsByCandidate[candidate.id] ?: return@forEach
                    when (verdicts[candidate.id]) {
                        AutofillFieldType.USERNAME -> usernameIds += autofillId
                        AutofillFieldType.PASSWORD -> passwordIds += autofillId
                        AutofillFieldType.UNKNOWN -> unknownIds += autofillId
                        else -> Unit
                    }
                }
                // Which field the user is standing in, taken from the structure rather than from the request.
                // FillContext.getFocusedId is null often enough to matter - Edge is one - and when it is, a row that
                // targets the focused field has nothing to target and the platform silently drops it.
                val focusedId = candidates.firstOrNull { it.focused }?.let { idsByCandidate[it.id] }
                return ParsedFields(
                    usernameIds,
                    passwordIds,
                    unknownIds,
                    webDomain,
                    webScheme,
                    verdicts,
                    idsByCandidate,
                    focusedId,
                )
            }
        }
    }

    /** Whether a package opens web pages in general, judged by whether it would take an arbitrary https link. */
    private fun isBrowser(packageName: String): Boolean =
        runCatching {
                val anyPage = Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")).addCategory(Intent.CATEGORY_BROWSABLE)
                packageManager.queryIntentActivities(anyPage, 0).any { it.activityInfo.packageName == packageName }
            }
            .getOrDefault(false)

    private fun applicationName(structure: AssistStructure): String =
        runCatching {
                val info =
                    packageManager.getApplicationInfo(
                        structure.activityComponent.packageName,
                        PackageManager.GET_META_DATA,
                    )
                packageManager.getApplicationLabel(info).toString()
            }
            .getOrDefault(structure.activityComponent.packageName)

    /** What a suggestion row is painted with: the app's own palette, in the app's own light or dark mode. */
    private class PresentationColors(val background: Int, val text: Int, val shaded: Int)

    private var presentationColors: PresentationColors? = null

    /**
     * The row colours for this request, generated from the same seed and mode the app itself is showing.
     *
     * The rows carry their background with them, so nothing depends on what the system paints behind the popup. Null
     * when the palette cannot be built, which leaves the layout's own black-on-white or white-on-dark pair in place.
     */
    private fun readPresentationColors(): PresentationColors? =
        runCatching {
                val theme = ThemeCache.read(this)
                val palette =
                    PaletteGenerator.generate(
                        theme.seed,
                        ThemeApplier.resolvesToDark(this, theme.mode),
                        theme.mode.isAmoled,
                        theme.tintedText,
                    )
                PresentationColors(
                    background = palette.getValue("npac_surface_container_high"),
                    text = palette.getValue("npac_on_surface"),
                    shaded = palette.getValue("npac_on_surface_variant"),
                )
            }
            .getOrNull()

    /** Which corner badge a row wears, and so which of the three choices it is. */
    private enum class Badge(val drawable: Int) {
        USERNAME(AppR.drawable.autofill_presentation_person_24),
        PASSWORD(AppR.drawable.autofill_presentation_key_24),
    }

    private fun createPresentation(
        title: String,
        subtitle: String,
        password: Password? = null,
        badge: Badge? = null,
        @DrawableRes icon: Int? = null,
        action: String? = null,
    ): RemoteViews =
        RemoteViews(packageName, AppR.layout.autofill_dataset_presentation).apply {
            setTextViewText(AppR.id.autofill_presentation_title, title)
            setTextViewText(AppR.id.autofill_presentation_subtitle, subtitle)
            // The rows for one entry differ only by their badge, which a screen reader cannot see. Naming the action
            // on the icon is what keeps them apart, and it replaces the layout's fixed "password" on every row.
            action?.let { setContentDescription(AppR.id.autofill_presentation_icon, it) }

            // An entry whose icon has not been downloaded gets the letter the server would draw for it, so its
            // rows look the same before the download as after.
            val favicon =
                password?.let { faviconStore.peek(it.id) ?: AutofillPresentationIcon.letter(it.url, it.label) }
            // The key badge carries the entry's security rating, in the colours the password list already uses, so the
            // meaning carries over. The person badge has no rating to show and takes the row's own text colour.
            val badgeColor =
                if (badge == Badge.PASSWORD) {
                    ContextCompat.getColor(
                        this@MyAutofillService,
                        PasswordStatus.from(password?.status ?: -1).colorResId,
                    )
                } else {
                    ContextCompat.getColor(this@MyAutofillService, AppR.color.autofill_presentation_text)
                }

            // The ImageView is untinted and the placeholder drawable tints itself, so a bitmap simply replaces it.
            // Clearing a tint here would need RemoteViews#setColorStateList, which is API 31.
            val composed =
                badge?.let { AutofillPresentationIcon.badged(this@MyAutofillService, favicon, it.drawable, badgeColor) }
            when {
                composed != null -> setImageViewBitmap(AppR.id.autofill_presentation_icon, composed)
                // No favicon to badge: a full size person or key says more than a blank square wearing a small one.
                badge != null -> setImageViewResource(AppR.id.autofill_presentation_icon, badge.drawable)
                favicon != null -> setImageViewBitmap(AppR.id.autofill_presentation_icon, favicon)
                icon != null -> setImageViewResource(AppR.id.autofill_presentation_icon, icon)
            }

            presentationColors?.let { colors ->
                setInt(AppR.id.autofill_presentation_root, "setBackgroundColor", colors.background)
                setTextColor(AppR.id.autofill_presentation_title, colors.text)
                setTextColor(AppR.id.autofill_presentation_subtitle, colors.shaded)
                // A glyph follows the text; a favicon, badged or not, keeps its own colours.
                val showsFavicon = composed != null || (badge == null && favicon != null)
                if (!showsFavicon) setInt(AppR.id.autofill_presentation_icon, "setColorFilter", colors.text)
            }
        }

    /**
     * One suggestion for [password], filling the fields it is given.
     *
     * With the app lock set it carries no values at all. It opens [AutofillUnlockActivity], which asks for the lock
     * and only then hands the values over; a suggestion that already held them would be filled by the system on a
     * tap, with nothing in between to ask.
     */
    private fun credentialDataset(
        password: Password,
        usernameIds: Collection<AutofillId>,
        passwordIds: Collection<AutofillId>,
        menuPresentation: RemoteViews,
        inlinePresentation: InlinePresentation?,
        datasetId: String,
    ): Dataset {
        if (storageManager.settings.value.appLockKind == AppLockKind.NONE) {
            return AutofillDatasetFactory.credentialDataset(
                password.username,
                password.password,
                usernameIds,
                passwordIds,
                menuPresentation,
                inlinePresentation,
                datasetId,
            )
        }
        val unlock =
            PendingIntent.getActivity(
                this,
                datasetId.hashCode(),
                Intent(this, AutofillUnlockActivity::class.java)
                    // Told apart by more than their extras, which do not count when two intents are compared.
                    .setData(Uri.fromParts("npac-autofill", datasetId, null))
                    .putExtra(AutofillUnlockActivity.EXTRA_PASSWORD_ID, password.id)
                    .putParcelableArrayListExtra(AutofillUnlockActivity.EXTRA_USERNAME_IDS, ArrayList(usernameIds))
                    .putParcelableArrayListExtra(AutofillUnlockActivity.EXTRA_PASSWORD_IDS, ArrayList(passwordIds)),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
            )
        return AutofillDatasetFactory.authenticationDataset(
            usernameIds + passwordIds,
            menuPresentation,
            inlinePresentation,
            unlock.intentSender,
            datasetId,
        )
    }

    private fun createSearchDataset(
        targetId: AutofillId,
        fields: ParsedFields,
        inlineRequest: InlineSuggestionsRequest?,
        inlineIndex: Int,
        targetKey: String?,
        initialQuery: String,
    ) =
        AutofillDatasetFactory.authenticationDataset(
            listOf(targetId),
            createPresentation(
                getString(AppR.string.search_all_passwords),
                getString(AppR.string.app_name),
                icon = AppR.drawable.autofill_presentation_search_24,
                action = getString(AppR.string.search_all_passwords),
            ),
            createInlinePresentation(
                getString(AppR.string.search_all_passwords),
                getString(AppR.string.app_name),
                inlineRequest,
                inlineIndex,
            ),
            PendingIntent.getActivity(
                    this,
                    targetId.hashCode(),
                    Intent(this, AutofillPickerActivity::class.java)
                        .putParcelableArrayListExtra(
                            AutofillPickerActivity.EXTRA_USERNAME_IDS,
                            ArrayList(fields.usernameIds),
                        )
                        .putParcelableArrayListExtra(
                            AutofillPickerActivity.EXTRA_PASSWORD_IDS,
                            ArrayList(fields.passwordIds),
                        )
                        .putExtra(AutofillPickerActivity.EXTRA_FOCUSED_ID, targetId)
                        .putExtra(AutofillPickerActivity.EXTRA_TARGET_KEY, targetKey)
                        .putExtra(AutofillPickerActivity.EXTRA_INITIAL_QUERY, initialQuery),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
                )
                .intentSender,
        )

    /**
     * Builds the keyboard suggestion chip.
     *
     * `InlineSuggestionUi` hands back an `InlineSuggestionUi.Content`, but the `Slice` inside it — the only thing
     * `InlinePresentation` accepts — is annotated as library-internal. There is no public accessor; the platform's own
     * autofill sample reads it the same way.
     */
    @SuppressLint("RestrictedApi")
    private fun createInlinePresentation(
        title: String,
        subtitle: String,
        request: InlineSuggestionsRequest?,
        index: Int,
        action: String? = null,
    ): InlinePresentation? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || request == null) return null
        if (index >= request.maxSuggestionCount) return null
        val spec =
            request.inlinePresentationSpecs.getOrNull(index)
                ?: request.inlinePresentationSpecs.lastOrNull()
                ?: return null
        if (!UiVersions.getVersions(spec.style).contains(UiVersions.INLINE_UI_VERSION_1)) return null

        val attribution =
            PendingIntent.getActivity(
                this,
                1,
                Intent(this, OverviewActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        val slice =
            InlineSuggestionUi.newContentBuilder(attribution)
                .setTitle(title)
                .setSubtitle(subtitle)
                .setStartIcon(Icon.createWithResource(this, AppR.drawable.icon_vpn_key_24))
                .setContentDescription(listOfNotNull(title, subtitle, action).joinToString(", "))
                .build()
                .slice
        return InlinePresentation(slice, spec, false)
    }

    private companion object {
        const val MASK_CHARACTERS = "\u2022\u25CF\u00B7*"
        /**
         * Entries offered, not rows: each one now produces up to three, so ten entries would be thirty rows in a
         * dropdown over someone's keyboard. Anyone with more matches than this wants the search row anyway.
         */
        const val MAX_CREDENTIAL_DATASETS = 5

        /** Chrome's release channels. Other browsers delegate without an extra opt-in and need no walkthrough. */
        val CHROME_PACKAGES = setOf("com.android.chrome", "com.chrome.beta", "com.chrome.dev", "com.chrome.canary")
    }
}
