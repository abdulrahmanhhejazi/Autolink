package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BluetoothAudio
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.example.model.AppLanguage
import com.example.ui.MonjaroStrings
import com.example.ui.components.CockpitCard
import com.example.ui.components.CockpitSectionHeader
import com.example.ui.theme.AuroraTeal
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.StatusConnected
import com.example.ui.theme.TextSecondary

@Composable
fun MonjaroGuideScreen(
    strings: MonjaroStrings,
    language: AppLanguage,
    modifier: Modifier = Modifier
) {
    val steps = if (language == AppLanguage.AR) {
        listOf(
            GuideStep(
                number = 1,
                icon = Icons.Filled.DirectionsCar,
                accent = AuroraTeal,
                title = "تثبيت «أوتو لينك» على شاشة المونجارو 2025 فقط",
                bullets = listOf(
                    "ثبّت التطبيق على شاشة جيلي مونجارو الأندرويد فقط — لا تحتاج لتثبيت أي تطبيق إضافي أو تشغيل أي سيرفر على جوالك.",
                    "عند فتح «أوتو لينك» لأول مرة، امنح صلاحية البلوتوث والواي فاي المباشر (Wi-Fi Direct) لتعمل شاشة المونجارو كرسيفر وكالة أصلي.",
                    "يُفضل إبقاء الدقة على «عريض مونجارو 1920×720» وكثافة 160 DPI لتتناسب تماماً مع الشاشة العريضة 12.3 بوصة."
                )
            ),
            GuideStep(
                number = 2,
                icon = Icons.Filled.Wifi,
                accent = ChampagneGold,
                title = "الربط اللاسلكي التلقائي (بدون وضع مطورين ولا سيرفر بالجوال)",
                bullets = listOf(
                    "اقترن جوالك الأندرويد ببلوتوث سيارة المونجارو بشكل عادي وتأكد من تفعيل «Android Auto اللاسلكي» في إعدادات جوالك العادية.",
                    "بمجرد فتح تطبيق «أوتو لينك» على شاشة المونجارو، تُنشئ الشاشة تلقائياً نقطة Wi-Fi Direct وترسل أمر الاستيقاظ عبر البلوتوث (RFCOMM) لجوالك المقترن.",
                    "يتعرف جوالك على شاشة المونجارو كوحدة سيارة أصلية، ويتصل تلقائياً بـ Wi-Fi Direct ويبدأ عرض Android Auto بملء الشاشة فوراً دون لمس الجوال."
                )
            ),
            GuideStep(
                number = 3,
                icon = Icons.Filled.Usb,
                accent = StatusConnected,
                title = "الربط المباشر بكابل USB (بدون إعدادات بالجوال)",
                bullets = listOf(
                    "اشبك جوالك الأندرويد بكابل بيانات أصلي في منفذ USB الأمامي المخصص للبيانات أسفل الكونسول.",
                    "وافق مرة واحدة على نافذة صلاحية USB على شاشة السيارة (Always allow).",
                    "يحوّل التطبيق الجوال تلقائياً إلى وضع Android Auto AOA 2.0 ويعرضه بملء الشاشة بأقل حرارة وأقل تأخير ممكن."
                )
            ),
            GuideStep(
                number = 4,
                icon = Icons.Filled.BluetoothAudio,
                accent = AuroraTeal,
                title = "توجيه الصوت وأزرار المقود",
                bullets = listOf(
                    "ابقِ وضع الصوت على «بلوتوث السيارة» (الافتراضي) للحفاظ على نقاء سماعات المونجارو وعمل أزرار المقود والمكالمات بسلاسة.",
                    "يمكنك التبديل في أي لحظة إلى «صوت التطبيق (PCM)» أو تغيير الوضع الليلي/النهاري من الزر العائم أثناء القيادة."
                )
            )
        )
    } else {
        listOf(
            GuideStep(
                number = 1,
                icon = Icons.Filled.DirectionsCar,
                accent = AuroraTeal,
                title = "Install Auto Link on the Monjaro 2025 Screen Only",
                bullets = listOf(
                    "Install this APK directly on the Geely Monjaro Android head unit — no extra app, no developer mode, and no server needed on your phone.",
                    "On first launch, grant Bluetooth and Nearby Wi-Fi permissions so the car screen can host its native Wi-Fi Direct AP.",
                    "Keep Resolution on 'Monjaro Wide 1920×720' and 160 DPI for crisp 12.3-inch display scaling."
                )
            ),
            GuideStep(
                number = 2,
                icon = Icons.Filled.Wifi,
                accent = ChampagneGold,
                title = "Native Wireless Auto (Zero Phone Server Required)",
                bullets = listOf(
                    "Pair your Android phone with the Monjaro's Bluetooth as usual and make sure Wireless Android Auto is enabled in your phone's standard settings.",
                    "When you open Auto Link on the Monjaro screen, it automatically creates a Wi-Fi Direct AP and sends the native Bluetooth RFCOMM projection handshake to your paired phone.",
                    "Your phone recognizes the Monjaro screen as a factory wireless head unit, joins Wi-Fi Direct automatically, and launches full-screen Android Auto hands-free."
                )
            ),
            GuideStep(
                number = 3,
                icon = Icons.Filled.Usb,
                accent = StatusConnected,
                title = "Direct USB Cable (Zero Phone Setup)",
                bullets = listOf(
                    "Plug your Android phone using a quality data cable into the Monjaro's front console USB data port.",
                    "Tap 'Always allow' once when the USB Host prompt appears on the car screen.",
                    "Auto Link automatically initiates Android Open Accessory (AOA 2.0) and enters full-screen projection with minimal phone heat and latency."
                )
            ),
            GuideStep(
                number = 4,
                icon = Icons.Filled.BluetoothAudio,
                accent = AuroraTeal,
                title = "Audio & Steering Controls",
                bullets = listOf(
                    "Keep Audio Routing on 'Car Bluetooth' (default) for crystal-clear factory audio and native steering-wheel volume/call buttons.",
                    "Tap the floating QuickOrb anytime during driving to toggle Car Bluetooth vs. Direct PCM audio, Day/Night maps, or aspect fill."
                )
            )
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = strings.guideTitle,
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = strings.guideIntro,
            style = MaterialTheme.typography.bodyMedium,
            color = TextSecondary
        )

        steps.forEach { step ->
            CockpitCard(accentBorder = step.accent.copy(alpha = 0.3f)) {
                CockpitSectionHeader(
                    icon = step.icon,
                    title = "${step.number}. ${step.title}",
                    accent = step.accent
                )
                Spacer(modifier = Modifier.height(12.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    step.bullets.forEach { line ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.Top
                        ) {
                            Box(
                                modifier = Modifier
                                    .padding(top = 7.dp)
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(step.accent)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = line,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.92f),
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }
    }
}

private data class GuideStep(
    val number: Int,
    val icon: ImageVector,
    val accent: Color,
    val title: String,
    val bullets: List<String>
)
