package pl.karteczki

import java.awt.Image
import java.awt.MenuItem
import java.awt.PopupMenu
import java.awt.SystemTray
import java.awt.TrayIcon
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.awt.image.BaseMultiResolutionImage
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.KeyStore
import javax.imageio.ImageIO
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import kotlin.concurrent.thread

private var lock: RandomAccessFile? = null // zamknięty (także przez GC) zwolniłby blokadę

/** Jak onlyInstance() w Main.kt, bez gniazd uniksowych: te w Windows działają nie wszędzie. */
fun onlyWindowsInstance(dir: File, tray: Boolean, show: () -> Unit): Boolean {
    val port = File(dir, "port")
    val local = InetAddress.getLoopbackAddress()
    lock = RandomAccessFile(File(dir, "lock"), "rw")
    if (lock!!.channel.tryLock() == null) {
        if (!tray) try { Socket(local, port.readText().toInt()).close() } catch (_: IOException) { } catch (_: NumberFormatException) { }
        return false
    }
    val server = ServerSocket(0, 50, local)
    port.writeText(server.localPort.toString())
    thread(isDaemon = true) { while (true) { server.accept().close(); show() } }
    return true
}

private var icon: TrayIcon? = null
@Volatile private var reminded: String? = null // notatka z ostatniego powiadomienia

/** [open] dostaje id notatki po kliknięciu powiadomienia, a null po kliknięciu ikony. */
fun windowsTray(name: String, open: (String?) -> Unit, items: List<Pair<String, () -> Unit>?>) {
    if (!SystemTray.isSupported()) return open(null) // bez ikony nie byłoby jak otworzyć okna
    val menu = PopupMenu()
    for (i in items) if (i == null) menu.addSeparator() else menu.add(MenuItem(i.first)).addActionListener { i.second() }
    val logo = resource("icon.png").use { ImageIO.read(it) }
    val sizes = listOf(16, 20, 24, 28, 32, 40, 48, 64) // dla każdego powiększenia ekranu osobny, gładko zmniejszony obrazek
    val image = BaseMultiResolutionImage(*sizes.map { logo.getScaledInstance(it, it, Image.SCALE_AREA_AVERAGING) }.toTypedArray())
    icon = TrayIcon(image, name, menu).apply {
        isImageAutoSize = true
        addMouseListener(object : MouseAdapter() {
            override fun mousePressed(e: MouseEvent) { reminded = null } // dwuklik ikony też wywołuje akcję poniżej
            override fun mouseClicked(e: MouseEvent) { if (e.button == MouseEvent.BUTTON1) open(null) }
        })
        addActionListener { reminded?.let(open) }
        SystemTray.getSystemTray().add(this)
    }
}

fun removeWindowsTray() { icon?.let { SystemTray.getSystemTray().remove(it) } }

// ponytail: kliknięcie otwiera notatkę z najnowszego powiadomienia; osobne dla każdego wymagałyby API toastów WinRT
fun windowsNotify(id: String, title: String, text: String) {
    reminded = id
    icon?.displayMessage(title, text.ifEmpty { " " }, TrayIcon.MessageType.NONE) // pustego Windows nie pokazuje
}

/** Lista Javy razem z certyfikatami Windows: ta druga zna własny urząd użytkownika, ale publiczne dociąga dopiero, gdy są potrzebne. */
fun trustWindowsCertificates() {
    val all = KeyStore.getInstance(File(System.getProperty("java.home"), "lib/security/cacerts"), null as CharArray?)
    val windows = KeyStore.getInstance("Windows-ROOT").apply { load(null, null) }
    for ((i, alias) in windows.aliases().toList().withIndex()) windows.getCertificate(alias)?.let { all.setCertificateEntry("windows-$i", it) }
    val trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(all) }
    SSLContext.setDefault(SSLContext.getInstance("TLS").apply { init(null, trust.trustManagers, null) })
}
