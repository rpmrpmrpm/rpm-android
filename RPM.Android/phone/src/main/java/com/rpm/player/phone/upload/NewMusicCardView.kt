package com.rpm.player.phone.upload

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.rpm.player.core.R
import com.rpm.player.phone.design.Backdrop
import com.rpm.player.phone.design.CARD_BLUR
import com.rpm.player.phone.design.Glyph
import com.rpm.player.phone.design.Ink
import com.rpm.player.phone.design.Weight
import com.rpm.player.phone.design.display
import com.rpm.player.phone.design.displayBold
import com.rpm.player.phone.design.frost

/**
 * The card that offers new music on the phone, above the strip or the mini player on whichever page is open: up to three
 * covers, how many tracks of which albums and their size, Upload, Not now, and the switch to upload new music without
 * asking. The shell dims the pages under it while it shows. The iPhone's `NewMusicCardView`.
 */
@Composable
internal fun NewMusicCardView(desk: UploadDesk, backdrop: Backdrop, modifier: Modifier = Modifier) {
    val items = desk.newMusic
    // Kept while the card leaves, so it does not go blank on its way down.
    val shown = remember { arrayOf(items) }
    if (items.isNotEmpty()) shown[0] = items
    AnimatedVisibility(
        items.isNotEmpty(),
        modifier,
        enter = fadeIn(tween(250)) + slideInVertically(tween(250)) { it / 2 },
        exit = fadeOut(tween(250)) + slideOutVertically(tween(250)) { it / 2 },
    ) {
        val words = rememberWords()
        val text = remember(shown[0], words) { NewMusicCard.text(shown[0], words) }
        val albumOf = remember(shown[0]) { shown[0].associate { it.id to it.albumId } }
        val shape = RoundedCornerShape(18.dp)
        Column(
            Modifier
                .fillMaxWidth()
                .shadow(15.dp, shape)
                .frost(backdrop, shape, CARD_BLUR)
                .clip(shape)
                .background(SHEET_BLUE.copy(alpha = 0.72f))
                .border(1.dp, Ink.white(0x24), shape)
                .clickable(remember { MutableInteractionSource() }, indication = null) {}
                .padding(16.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(COVER + COVER_STEP * (text.covers.size - 1).coerceAtLeast(0)).height(COVER)) {
                    text.covers.forEachIndexed { at, song ->
                        Box(Modifier.offset(x = COVER_STEP * at)) {
                            PhoneSleeve(rememberPhoneCover(song, COVER, albumOf[song]), COVER, ground = Color(0xFF1A1F29))
                        }
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    BasicText(text.title, style = displayBold(16f).copy(color = Color.White))
                    BasicText(text.line, style = display(12.5f).copy(color = Ink.white(0x8C)))
                }
            }
            Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GlyphButton(Glyph.cloudUpload, stringResource(R.string.Upload_Upload), Modifier.weight(1f), Weight.Primary, stretches = true, onClick = desk::uploadNewMusic)
                GlyphButton(null, stringResource(R.string.Rip_OfferLater), Modifier.weight(1f), stretches = true, onClick = desk::notNow)
            }
            Rule(0x1A, Modifier.padding(top = 12.dp))
            SwitchRow(desk.withoutAsking, desk::changeWithoutAsking, Modifier.padding(top = 12.dp)) {
                BasicText(stringResource(R.string.Upload_NewWithoutAsking), style = display(13f).copy(color = Ink.white(0xBF)))
            }
        }
    }
}

private val COVER = 44.dp
private val COVER_STEP = 14.dp
