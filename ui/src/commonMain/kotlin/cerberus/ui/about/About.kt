package cerberus.ui.about

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import cerberus.core.update.GITHUB_REPO
import cerberus.core.update.Updater
import cerberus.ui.Format
import cerberus.ui.components.ButtonKind
import cerberus.ui.components.CerberusButton
import cerberus.ui.components.ControlShape
import cerberus.ui.components.Divider
import cerberus.ui.components.Glyph
import cerberus.ui.components.Heading
import cerberus.ui.components.ListRow
import cerberus.ui.components.MeanderBand
import cerberus.ui.components.MeanderProgress
import cerberus.ui.components.Panel
import cerberus.ui.components.PanelShape
import cerberus.ui.components.Toggle
import cerberus.ui.emblem.EmblemMark
import cerberus.ui.res.Res
import cerberus.ui.res.autor
import cerberus.ui.theme.Cerberus
import org.jetbrains.compose.resources.painterResource

private const val SITE = "https://antoniorafael.com.br"
private const val GITHUB = "https://github.com/Ald3b4r4n"
private const val LINKEDIN = "https://www.linkedin.com/in/antonio-rafael-souza-cruz-de-noronha-249539111/"
private const val REPO = "https://github.com/$GITHUB_REPO"

/** O que muda entre PC e Android na tela Sobre. */
class AboutInfo(val summary: String, val limits: String, val stack: String, val licenses: List<Pair<String, String>>)

/** Tela Sobre, com a mesma organização do Vortex e do Nephalem: autor, atualização, projeto e licenças. */
@Composable
fun ColumnScope.AboutSections(info: AboutInfo, updater: Updater, autoCheck: Boolean, onAutoCheck: (Boolean) -> Unit) {
    val uri = LocalUriHandler.current
    fun open(url: String) { runCatching { uri.openUri(url) } }
    val c = Cerberus.colors

    Column(Modifier.fillMaxWidth().clip(PanelShape).background(c.surface), horizontalAlignment = Alignment.CenterHorizontally) {
        MeanderBand(Modifier.padding(top = 14.dp), color = c.accent)
        Image(
            painterResource(Res.drawable.autor), "Foto de Antônio Rafael",
            Modifier.padding(top = 26.dp, bottom = 16.dp).size(120.dp).clip(CircleShape).border(3.dp, c.accent, CircleShape),
            contentScale = ContentScale.Crop,
        )
        Text("Antônio Rafael", Modifier.semantics { heading() }, style = Cerberus.type.title)
        Text("Desenvolvedor Android e Desktop", Modifier.padding(top = 4.dp), style = Cerberus.type.bodyStrong, color = c.accentText, textAlign = TextAlign.Center)
        Text("CEO, A&R Software Development", Modifier.padding(top = 2.dp, bottom = 26.dp), style = Cerberus.type.small, color = c.muted, textAlign = TextAlign.Center)
        MeanderBand(Modifier.padding(bottom = 14.dp), color = c.accent)
    }

    UpdateCard(updater) {
        Divider(Modifier.padding(top = 14.dp))
        ListRow("Procurar versões novas ao abrir", subtitle = "Só consulta o GitHub. Baixar e instalar sempre depende de você.", onClick = { onAutoCheck(!autoCheck) }) {
            Toggle(autoCheck, onAutoCheck, "Procurar versões novas ao abrir")
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            "Projeto e desenvolvo aplicativos Android, nativos em Kotlin e multiplataforma em Flutter, e softwares para desktop em C++, C# e Python. " +
                "Arquitetura sólida, desempenho e qualidade, do protótipo à entrega.",
            style = Cerberus.type.body,
        )
        Text(
            "Engenheiro de Software, policial militar, casado e pai. Fundei a A&R Software Development para construir produtos digitais que resolvem problemas reais do dia a dia.",
            style = Cerberus.type.body, color = c.muted,
        )
    }

    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val android: @Composable (Modifier) -> Unit = { m -> Stack(Glyph.PHONE, "Android", "Apps nativos e multiplataforma, offline-first.", listOf("Kotlin", "Jetpack Compose", "Flutter", "Dart", "Room"), m) }
        val desktop: @Composable (Modifier) -> Unit = { m -> Stack(Glyph.COMPUTER, "Desktop", "Software para Windows, do utilitário ao runtime nativo.", listOf("C++", "C#", "Python", "Kotlin", "Compose Multiplatform", "CMake"), m) }
        if (maxWidth > 640.dp) Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            android(Modifier.weight(1f).fillMaxHeight()); desktop(Modifier.weight(1f).fillMaxHeight())
        } else Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { android(Modifier); desktop(Modifier) }
    }

    Heading("Links")
    Panel(padding = PaddingValues(horizontal = 20.dp, vertical = 6.dp)) {
        Link(Glyph.GLOBE, "Site e portfólio", "antoniorafael.com.br") { open(SITE) }
        Divider()
        Link(Glyph.CODE, "Repositório do Cerberus", REPO.removePrefix("https://")) { open(REPO) }
        Divider()
        Link(Glyph.CODE, "GitHub", GITHUB.removePrefix("https://")) { open(GITHUB) }
        Divider()
        Link(Glyph.BRIEFCASE, "LinkedIn", "Antônio Rafael Souza Cruz de Noronha") { open(LINKEDIN) }
    }

    Heading("Sobre o Cerberus")
    Panel {
        Text(info.summary, style = Cerberus.type.body)
        Text(info.limits, Modifier.padding(top = 10.dp), style = Cerberus.type.small, color = c.muted)
    }

    Heading("Licenças")
    Panel(padding = PaddingValues(horizontal = 20.dp, vertical = 6.dp)) {
        (listOf("Cerberus" to "GPL-3.0, código aberto") + info.licenses).forEachIndexed { i, (name, license) ->
            if (i > 0) Divider()
            ListRow(name, subtitle = license)
        }
    }

    Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
        EmblemMark(Modifier.width(40.dp))
        Column {
            Text("Cerberus ${updater.version}", style = Cerberus.type.bodyStrong)
            Text(info.stack, style = Cerberus.type.small, color = c.muted)
        }
    }
    Text("Feito no Brasil por Antônio Rafael", Modifier.fillMaxWidth().padding(bottom = 16.dp), style = Cerberus.type.small, color = c.muted, textAlign = TextAlign.Center)
}

@Composable
private fun Stack(glyph: Glyph, title: String, lead: String, tech: List<String>, modifier: Modifier) = Panel(modifier) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Glyph(glyph, size = 24.dp, tint = Cerberus.colors.accentText)
        Heading(title)
    }
    Text(lead, Modifier.padding(top = 8.dp, bottom = 14.dp), style = Cerberus.type.small, color = Cerberus.colors.muted)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        tech.forEach { Text(it, Modifier.clip(ControlShape).background(Cerberus.colors.raised).padding(horizontal = 10.dp, vertical = 5.dp), style = Cerberus.type.small) }
    }
}

@Composable
private fun Link(glyph: Glyph, title: String, address: String, onClick: () -> Unit) =
    ListRow(title, subtitle = address, leading = { Glyph(glyph, size = 22.dp, tint = Cerberus.colors.accentText) }, onClick = onClick) {
        Glyph(Glyph.EXTERNAL, size = 18.dp, tint = Cerberus.colors.muted, description = "Abre no navegador")
    }

/** Aviso curto para a tela inicial: só aparece quando há versão nova. */
@Composable
fun UpdateBanner(updater: Updater, modifier: Modifier = Modifier) {
    val state by updater.state.collectAsState()
    val failedInstall = (state as? Updater.State.Failed)?.release != null
    if (state is Updater.State.Available || state is Updater.State.Downloading || state is Updater.State.Ready || failedInstall) UpdateCard(updater, modifier, compact = true)
}

/** Verificar, baixar com andamento e instalar a versão publicada no GitHub. */
@Composable
fun UpdateCard(updater: Updater, modifier: Modifier = Modifier, compact: Boolean = false, footer: (@Composable ColumnScope.() -> Unit)? = null) {
    val state by updater.state.collectAsState()
    val uri = LocalUriHandler.current
    val c = Cerberus.colors
    val news = state is Updater.State.Available || state is Updater.State.Downloading || state is Updater.State.Ready
    Panel(modifier.border(1.dp, if (news) c.accent else Color.Transparent, PanelShape)) {
        when (val s = state) {
            Updater.State.Idle -> {
                Status(Glyph.REFRESH, "Versão ${updater.version}", "As versões novas saem no GitHub.")
                Actions { CerberusButton("Procurar atualização", { updater.check() }) }
            }
            Updater.State.Checking -> Row(Modifier.heightIn(min = 44.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(22.dp), c.accent, 2.dp)
                Text("Consultando o GitHub", style = Cerberus.type.body)
            }
            is Updater.State.UpToDate -> {
                Status(Glyph.CHECK, "Você está na versão mais recente", if (s.latest.toString() == updater.version) "Instalada: ${updater.version}" else "Instalada: ${updater.version}. Publicada: ${s.latest}")
                Actions { CerberusButton("Procurar de novo", { updater.check() }) }
            }
            is Updater.State.Available -> {
                val size = s.asset?.size?.takeIf { it > 0 }?.let { ", ${Format.size(it)} para baixar" }.orEmpty()
                Status(Glyph.DOWNLOAD, "Cerberus ${s.release.version} disponível", "Você usa a ${updater.version}$size")
                val notes = plainNotes(s.release.notes)
                if (!compact && notes.isNotEmpty()) Text(notes, Modifier.padding(top = 12.dp).heightIn(max = 180.dp).verticalScroll(rememberScrollState()), style = Cerberus.type.small, color = c.muted)
                Actions {
                    if (s.asset != null) CerberusButton("Baixar atualização", { updater.download(s.release) }, kind = ButtonKind.PRIMARY, glyph = Glyph.DOWNLOAD)
                    CerberusButton("Ver no GitHub", { runCatching { uri.openUri(s.release.pageUrl) } }, kind = ButtonKind.QUIET)
                }
            }
            is Updater.State.Downloading -> {
                Status(Glyph.DOWNLOAD, "Baixando a ${s.release.version}", s.progress?.let { "${(it * 100).toInt()}%" } ?: "Começando")
                MeanderProgress(s.progress, Modifier.padding(top = 14.dp))
                Actions { CerberusButton("Cancelar", updater::cancel, glyph = Glyph.STOP) }
            }
            is Updater.State.Ready -> {
                val msi = s.file.name.endsWith(".msi", ignoreCase = true)
                Status(
                    Glyph.CHECK, "Cerberus ${s.release.version} pronto para instalar",
                    if (msi) "Arquivo conferido. O Cerberus fecha, instala e abre de novo; a vigilância para por instantes." else "Arquivo e assinatura conferidos.",
                )
                if (!updater.canInstall()) {
                    Text("O Android pede sua permissão para o Cerberus instalar a própria atualização.", Modifier.padding(top = 10.dp), style = Cerberus.type.small, color = c.muted)
                    Actions {
                        CerberusButton("Permitir", updater::askPermission, kind = ButtonKind.PRIMARY)
                        CerberusButton("Instalar", { updater.install(s.file) })
                    }
                } else Actions { CerberusButton("Instalar agora", { updater.install(s.file) }, kind = ButtonKind.PRIMARY) }
            }
            is Updater.State.Failed -> {
                Status(Glyph.ALERT, "Não foi possível atualizar", s.message)
                Actions { CerberusButton("Tentar de novo", { s.release?.let(updater::download) ?: updater.check() }) }
            }
        }
        footer?.invoke(this)
    }
}

@Composable
private fun Status(glyph: Glyph, title: String, text: String) = Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
    Glyph(glyph, size = 26.dp, tint = Cerberus.colors.accentText)
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = Cerberus.type.bodyStrong)
        Text(text, style = Cerberus.type.small, color = Cerberus.colors.muted)
    }
}

@Composable
private fun Actions(content: @Composable () -> Unit) = Box(Modifier.padding(top = 14.dp)) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
}

/** Notas da release sem a marcação do Markdown nem as tabelas de arquivos. */
internal fun plainNotes(notes: String): String = notes.lines()
    .filterNot { it.trimStart().startsWith("|") || it.trim().matches(Regex("-{3,}")) }
    .joinToString("\n") { it.trim().replace(Regex("^#+\\s*"), "").replace(Regex("^[-*]\\s+"), "• ").replace("**", "").replace("`", "") }
    .replace(Regex("\n{3,}"), "\n\n").trim()
