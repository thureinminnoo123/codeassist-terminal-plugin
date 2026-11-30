package com.terminal.plugin.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.terminal.plugin.SetupStatus
import com.terminal.plugin.TerminalController
import com.terminal.plugin.engine.BootstrapInstaller
import com.terminal.plugin.engine.BootstrapRelease
import com.terminal.plugin.engine.InstallPhase

/** Offers to install the Linux tools, and shows how that is going. Nothing once they are installed. */
@Composable
internal fun SetupBanner(controller: TerminalController, colors: TerminalColors) {
    val status = controller.setup ?: return
    val shape = RoundedCornerShape(10.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .background(colors.screen, shape)
            .border(1.dp, colors.border, shape)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val release = BootstrapRelease.current
        val title: String
        val detail: String
        when (status) {
            is SetupStatus.Offer -> {
                title = "Install Linux tools: bash, python, git, ssh"
                detail = "${BootstrapInstaller.megabytes(release.size)} download · about " +
                    "${BootstrapInstaller.megabytes(release.unpackedSize)} on this device"
            }
            is SetupStatus.Working -> {
                title = when (status.phase) {
                    InstallPhase.DOWNLOADING -> "Downloading ${percent(status.done, status.total)}"
                    InstallPhase.VERIFYING -> "Checking the download…"
                    InstallPhase.EXTRACTING -> "Unpacking ${percent(status.done, status.total)}"
                    InstallPhase.CONFIGURING -> "Setting up packages…"
                }
                detail = "Keep the IDE open until this finishes."
            }
            is SetupStatus.Failed -> {
                title = "Linux tools were not installed"
                detail = status.message
            }
            is SetupStatus.Blocked -> {
                title = "Linux tools can't be installed"
                detail = status.message
            }
        }
        Column(Modifier.weight(1f)) {
            Text(title, color = if (status is SetupStatus.Failed) colors.error else colors.text, fontSize = 12.sp)
            Text(detail, color = colors.muted, fontSize = 11.sp, maxLines = 6, overflow = TextOverflow.Ellipsis)
        }
        when {
            status is SetupStatus.Offer -> Chip("Install", colors, tint = colors.accent) { controller.install() }
            status is SetupStatus.Failed -> Chip("Retry", colors, tint = colors.accent) { controller.install() }
            status is SetupStatus.Working && status.phase != InstallPhase.CONFIGURING ->
                Chip("Cancel", colors) { controller.cancelInstall() }
        }
    }
}

private fun percent(done: Long, total: Long): String = if (total > 0) "${done * 100 / total}%" else ""
