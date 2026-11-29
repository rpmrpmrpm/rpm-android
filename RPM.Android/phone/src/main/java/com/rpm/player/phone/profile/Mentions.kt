package com.rpm.player.phone.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import com.rpm.player.core.R
import com.rpm.player.core.cloud.PersonProfile
import com.rpm.player.phone.design.Glyph
import com.rpm.player.phone.design.display
import com.rpm.player.phone.design.icon
import com.rpm.player.phone.design.system

/** The colour of an @mention in a post, and of a developer's name: rpm's cyan, apart from the supporters' gold. */
internal val MENTION = Color(0xFF04C8FF)

/** A developer's name and mark. Developers are made only on the admin site. */
internal val DEVELOPER = Color(0xFF6CF0C2)

/**
 * Opens the page of the person an @mention names, by their username. Provided by the shell, which asks the server whose
 * username it is; null where nothing can be opened, and the mention is then drawn but not tappable.
 */
val LocalMentionOpener = staticCompositionLocalOf<((String) -> Unit)?> { null }

/** One @mention in a text: where it is (the "@" included) and the username it names, lower case. */
internal data class Mention(val range: IntRange, val username: String)

private val AT = Regex("(?<![A-Za-z0-9_.@])@([A-Za-z0-9][A-Za-z0-9_.]*)")

/**
 * The @mentions in [text], as the server reads them: "@" and a username, not inside a word or an e-mail address. A
 * sentence's full stop after a name is not part of it, and a name that cannot be a username is left as words.
 */
internal fun mentionsIn(text: String): List<Mention> = AT.findAll(text).mapNotNull { match ->
    val name = match.groupValues[1].trimEnd('.')
    if (!PersonProfile.isUsername(name.lowercase())) return@mapNotNull null
    Mention(match.range.first until match.range.first + 1 + name.length, name.lowercase())
}.toList()

/**
 * The words of a post or a reply, with every @mention in [MENTION]'s colour. A tap on one opens that person's page
 * ([LocalMentionOpener]); the rest of the text passes its taps on, so the post itself still opens.
 */
@Composable
internal fun PostText(text: String, style: TextStyle, modifier: Modifier = Modifier) {
    val open = LocalMentionOpener.current
    val mentions = remember(text) { mentionsIn(text) }
    if (mentions.isEmpty()) {
        BasicText(text, modifier, style = style)
        return
    }
    val shown = remember(text, open) {
        buildAnnotatedString {
            var at = 0
            for (mention in mentions) {
                append(text.substring(at, mention.range.first))
                val link = LinkAnnotation.Clickable(
                    tag = mention.username,
                    styles = TextLinkStyles(SpanStyle(color = MENTION, fontWeight = FontWeight.SemiBold)),
                ) { open?.invoke(mention.username) }
                withLink(link) { append(text.substring(mention.range)) }
                at = mention.range.last + 1
            }
            append(text.substring(at))
        }
    }
    BasicText(shown, modifier, style = style)
}

/** The mark beside a developer's name: the code glyph in the developers' colour. */
@Composable
internal fun DeveloperMark(size: Float = 11f) {
    val label = stringResource(R.string.Profile_Developer)
    BasicText(Glyph.code, Modifier.semantics { contentDescription = label }, style = icon(size).copy(color = DEVELOPER))
}

/** The pill under a developer's name on their page, beside their badge. */
@Composable
internal fun DeveloperPill() {
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier
            .clip(shape)
            .background(DEVELOPER.copy(alpha = 0.14f))
            .border(1.dp, DEVELOPER.copy(alpha = 0.6f), shape)
            .padding(horizontal = 12.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(Glyph.code, style = icon(11f).copy(color = DEVELOPER))
        BasicText(stringResource(R.string.Profile_Developer), style = system(13f, FontWeight.SemiBold).copy(color = DEVELOPER))
    }
}
