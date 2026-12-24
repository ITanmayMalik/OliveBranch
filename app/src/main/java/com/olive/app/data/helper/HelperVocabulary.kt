// Words that mean the same thing across English, French, Spanish, Arabic and Chinese.
package com.olive.app.data.helper

/** A shared meaning, so a question in one language or wording still finds the right entry. */
internal enum class HelperConcept(vararg terms: String) {
    VIDEO("video", "videocall", "facetime", "face to face", "vidéo", "appel vidéo", "videollamada", "فيديو", "مرئي", "视频"),
    CALL("call", "voice call", "appel", "appeler", "llamada", "llamar", "مكالمه", "اتصال", "通话", "打电话", "语音"),
    MESSAGES("message", "chat", "text", "conversation", "messagerie", "discussion", "mensaje", "conversación", "رساله", "رسائل", "محادثه", "دردشه", "消息", "聊天", "信息"),
    NOTES("note", "journal", "diary", "incident", "evidence", "record", "preuve", "nota", "diario", "incidente", "prueba", "ملاحظه", "ملاحظات", "حادثه", "دليل", "笔记", "记录", "日记", "证据"),
    PLAN("safety plan", "plan", "plan de sécurité", "plan de seguridad", "خطه", "安全计划", "计划"),
    DOCUMENTS("document", "file", "passport", "papers", "scan", "fichier", "passeport", "papiers", "documento", "archivo", "pasaporte", "مستند", "وثيقه", "وثائق", "جواز", "文件", "证件", "护照"),
    LOCATION("location", "map", "gps", "where i am", "position", "localisation", "carte", "ubicación", "mapa", "موقع", "خريطه", "位置", "地图", "定位"),
    CAMERA("camera", "photo", "picture", "appareil photo", "caméra", "cámara", "foto", "كاميرا", "صوره", "صور", "相机", "照片", "拍照"),
    HOTLINE("hotline", "helpline", "help line", "crisis line", "support line", "phone number", "number to call", "talk to someone", "who can i call", "ligne d aide", "ligne d écoute", "numéro", "parler à quelqu un", "línea de ayuda", "línea de crisis", "teléfono de ayuda", "número", "hablar con alguien", "خط المساعده", "خط الدعم", "رقم", "热线", "求助电话", "电话号码"),
    SHELTER("shelter", "safe house", "housing", "somewhere to stay", "place to stay", "refuge", "hébergement", "maison d hébergement", "refugio", "albergue", "casa de acogida", "مأوي", "ملجأ", "سكن آمن", "庇护", "避难所", "收容所", "住处"),
    LEGAL("lawyer", "legal", "court", "restraining order", "protection order", "custody", "avocat", "juridique", "tribunal", "abogado", "legal aid", "juzgado", "محامي", "قانوني", "محكمه", "律师", "法律", "法院"),
    COUNSEL("counselling", "counseling", "counsellor", "counselor", "therapy", "therapist", "thérapie", "conseiller", "psychologue", "terapia", "consejería", "psicólogo", "استشاره", "علاج نفسي", "咨询", "心理"),
    PIN("pin", "password", "passcode", "unlock", "log in", "sign in", "mot de passe", "code", "contraseña", "clave", "كلمه المرور", "رمز", "密码"),
    SETTINGS("setting", "preference", "language", "theme", "dark mode", "notification", "paramètre", "réglage", "langue", "ajuste", "configuración", "idioma", "إعدادات", "لغه", "إشعار", "设置", "语言", "通知"),
    CONTACTS("contact", "friend", "safe contact", "trusted person", "invite", "ami", "proche", "amigo", "contacto", "صديق", "اصدقاء", "جهه اتصال", "جهات", "联系人", "朋友", "好友"),
    PROFILE("profile", "account", "my name", "profil", "compte", "perfil", "cuenta", "ملف شخصي", "حساب", "个人资料", "账户", "账号"),
    ACTIVITY("activity", "history", "log", "activité", "historique", "actividad", "historial", "نشاط", "سجل", "活动", "历史"),
    DISTRESS("panic", "anxious", "anxiety", "stress", "overwhelmed", "angoisse", "anxiété", "panique", "ansiedad", "pánico", "estrés", "قلق", "توتر", "焦虑", "紧张"),
    PRIVACY("privacy", "private", "who can see", "tracked", "saved", "stored", "confidential", "confidentialité", "privé", "confidentiel", "privacidad", "privado", "confidencial", "خصوصيه", "خاص", "سري", "隐私", "保密"),
    EXIT("quick exit", "exit", "hide", "close fast", "close quickly", "leave the app", "disguise", "cover app", "sortie rapide", "cacher", "masquer", "quitter vite", "salida rápida", "ocultar", "esconder", "salir rápido", "خروج سريع", "اخفاء", "اخفي", "快速退出", "隐藏", "伪装"),
    SHIFT("shift", "clock out", "clock in", "clocked out", "off duty", "on duty", "quart", "service", "pointage", "turno", "fichar", "salida del turno", "مناوبه", "ورديه", "دوام", "班次", "下班", "打卡", "值班", "轮班"),
    HANDOVER("handover", "new staff", "staff member", "replace", "someone new", "support worker", "intervenant", "nouvel intervenant", "relève", "personal nuevo", "relevo", "trabajador de apoyo", "موظف", "تسليم", "工作人员", "交接", "换人"),
    HELPER("helper", "assistant", "bot", "assistente", "asistente", "ayudante", "aide privée", "مساعد", "助手"),
    TOUR("walkthrough", "tour", "tutorial", "guide", "visite guidée", "tutoriel", "recorrido", "guía", "جوله", "دليل الاستخدام", "教程", "导览");

    /** Folded forms, computed once. */
    val terms: List<String> = terms.map(HelperMatching::normalize).filter(String::isNotEmpty).distinct()

    companion object {
        /**
         * Finds the meanings mentioned in folded text.
         *
         * @param normalized Folded text.
         * @param typos Whether single words may be slightly misspelled.
         */
        fun of(normalized: String, typos: Boolean = false): Set<HelperConcept> {
            val words = if (typos) normalized.split(' ').filter { it.length >= 5 } else emptyList()
            return entries.filterTo(mutableSetOf()) { concept ->
                concept.terms.any { term ->
                    HelperMatching.contains(normalized, term) ||
                        (term.length >= 5 && ' ' !in term && words.any { HelperMatching.similar(it, term) })
                }
            }
        }

        /**
         * The meaning of an app page, so a question finds its topic even when the wording differs.
         *
         * @param page Safe page name, or null.
         */
        fun forPage(page: String?): HelperConcept? = when (page) {
            "Notes" -> NOTES
            "Messages" -> MESSAGES
            "Profile" -> PROFILE
            "Contacts" -> CONTACTS
            "Settings" -> SETTINGS
            "Activity" -> ACTIVITY
            "Hotlines" -> HOTLINE
            "SafetyPlan" -> PLAN
            "StaffHelp" -> HANDOVER
            "Documents" -> DOCUMENTS
            "Camera" -> CAMERA
            "Location" -> LOCATION
            "Walkthrough" -> TOUR
            else -> null
        }
    }
}
