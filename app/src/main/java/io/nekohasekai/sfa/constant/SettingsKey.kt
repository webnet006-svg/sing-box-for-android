package io.nekohasekai.sfa.constant

object SettingsKey {
    const val SELECTED_PROFILE = "selected_profile"
    const val SERVICE_MODE = "service_mode"
    const val CHECK_UPDATE_ENABLED = "check_update_enabled"
    const val UPDATE_CHECK_PROMPTED = "update_check_prompted"
    const val UPDATE_SOURCE = "update_source"
    const val UPDATE_TRACK = "update_track"
    const val GITHUB_TOKEN = "github_token"
    const val FDROID_MIRROR_URL = "fdroid_mirror_url"
    const val FDROID_CUSTOM_MIRRORS = "fdroid_custom_mirrors"
    const val SILENT_INSTALL_ENABLED = "silent_install_enabled"
    const val SILENT_INSTALL_METHOD = "silent_install_method"
    const val AUTO_UPDATE_ENABLED = "auto_update_enabled"
    const val DYNAMIC_NOTIFICATION = "dynamic_notification"
    const val DISABLE_DEPRECATED_WARNINGS = "disable_deprecated_warnings"

    const val AUTO_REDIRECT = "auto_redirect"
    const val PER_APP_PROXY_ENABLED = "per_app_proxy_enabled"
    const val PER_APP_PROXY_MODE = "per_app_proxy_mode"
    const val PER_APP_PROXY_LIST = "per_app_proxy_list"
    const val PER_APP_PROXY_MANAGED_MODE = "per_app_proxy_managed_mode"
    const val PER_APP_PROXY_MANAGED_LIST = "per_app_proxy_managed_list"
    const val PER_APP_PROXY_PACKAGE_QUERY_MODE = "per_app_proxy_package_query_mode"

    const val ALLOW_BYPASS = "allow_bypass"
    const val AD_BLOCK_ENABLED = "ad_block_enabled"
    const val SYSTEM_PROXY_ENABLED = "system_proxy_enabled"

    // Apparence : palette + mode appliqués à toute l'interface, thème personnalisé.
    const val THEME_KEY = "theme_key"
    const val THEME_MODE = "theme_mode"

    /** Thème personnalisé : paquet JSON `.a2mtheme` compact (13 couleurs). */
    const val CUSTOM_THEME = "custom_theme"

    // Options anti-censure et modes avancés : persistées et affichées, notice
    // « non raccordé au moteur » tant que la décoration correspondante n'existe pas.
    const val TLS_FRAGMENT = "tls_fragment"
    const val SNI_ENABLED = "sni_enabled"
    const val GAMING_MODE = "gaming_mode"
    const val CONNECTION_TIMEOUT_SEC = "connection_timeout_sec"
    const val RECONNECT_DELAY_SEC = "reconnect_delay_sec"
    const val BACKGROUND_BEHAVIOR = "background_behavior"

    // IP Finder : ciblage de l'IP du réseau mobile (règles ^/$/=, historique, auto-connect).
    const val IP_FINDER_RULES = "ip_finder_rules"
    const val IP_FINDER_AUTO_CONNECT = "ip_finder_auto_connect"
    const val IP_FINDER_HISTORY = "ip_finder_history"
    const val IP_FINDER_CYCLES = "ip_finder_cycles"
    const val IP_FINDER_PAUSE_SEC = "ip_finder_pause_sec"

    /** Consommation journalière : lignes `date|descendants|montants` (90 jours). */
    const val DAILY_TRAFFIC = "daily_traffic"

    // Retour tactile (clics dans les réglages) : sound / vibrate / silent.
    const val CLICK_FEEDBACK = "click_feedback"
    const val A2M_FONT_ID = "a2m_font_id"
    const val A2M_ORB_ANIMATION_ID = "a2m_orb_animation_id"
    const val A2M_SOUNDS_ENABLED = "a2m_sounds_enabled"
    const val A2M_SILENCE_MODE = "a2m_silence_mode"
    const val A2M_VIBRATIONS_ENABLED = "a2m_vibrations_enabled"
    const val A2M_CLICK_SOUND_ID = "a2m_click_sound_id"

    const val PRIVILEGE_SETTINGS_ENABLED = "hide_settings_enabled"
    const val PRIVILEGE_SETTINGS_LIST = "hide_settings_list"
    const val PRIVILEGE_SETTINGS_INTERFACE_RENAME_ENABLED = "hide_settings_interface_rename_enabled"
    const val PRIVILEGE_SETTINGS_INTERFACE_PREFIX = "hide_settings_interface_prefix"

    // OOM killer
    const val OOM_KILLER_ENABLED = "oom_killer_enabled"
    const val OOM_KILLER_DISABLED = "oom_killer_disabled"
    const val OOM_MEMORY_LIMIT_MB = "oom_memory_limit_mb"

    // Power report
    const val POWER_REPORT_ENABLED = "power_report_enabled"
    const val CRASH_LOGGING_ENABLED = "crash_logging_enabled"

    // dashboard
    const val DASHBOARD_ITEM_ORDER = "dashboard_item_order"
    const val DASHBOARD_DISABLED_ITEMS = "dashboard_disabled_items"

    // Organisation durable de l'écran Serveurs.
    const val SERVERS_SORT = "servers_sort"
    const val SERVERS_VIEW = "servers_view"
    const val SERVERS_SIZE = "servers_size"

    // Remote Control
    const val ACTIVE_REMOTE_SERVER_ID = "active_remote_server_id"

    // Tailscale SSH
    const val TAILSCALE_SSH_REMEMBERED_USERNAMES = "tailscale_ssh_remembered_usernames"
    const val TAILSCALE_SSH_REMEMBERED_TERMINAL_TYPES = "tailscale_ssh_remembered_terminal_types"
    const val TAILSCALE_SSH_QUICK_CONNECT_PEERS = "tailscale_ssh_quick_connect_peers"
    const val TAILSCALE_SSH_LIGHT_THEME = "tailscale_ssh_light_theme"
    const val TAILSCALE_SSH_DARK_THEME = "tailscale_ssh_dark_theme"
    const val TAILSCALE_SSH_FONT_FAMILY = "tailscale_ssh_font_family"
    const val TAILSCALE_SSH_FONT_SIZE = "tailscale_ssh_font_size"
    const val TAILSCALE_SSH_CUSTOM_FONT_PATH = "tailscale_ssh_custom_font_path"
    const val TAILSCALE_SSH_LIGHT_CONFIG = "tailscale_ssh_light_config"
    const val TAILSCALE_SSH_DARK_CONFIG = "tailscale_ssh_dark_config"
    const val TAILSCALE_SSH_FONT_FOLLOW_THEME = "tailscale_ssh_font_follow_theme"

    // cache
    const val STARTED_BY_USER = "started_by_user"
    const val CACHED_UPDATE_INFO = "cached_update_info"
    const val CACHED_APK_PATH = "cached_apk_path"
    const val LAST_SHOWN_UPDATE_VERSION = "last_shown_update_version"

    // A2M TUN — décorations de configuration réelles
    const val DNS_OVERRIDE_ENABLED = "dns_override_enabled"
    const val DNS_REMOTE_TYPE = "dns_remote_type"
    const val DNS_REMOTE_SERVER = "dns_remote_server"
    const val DNS_BOOTSTRAP_SERVER = "dns_bootstrap_server"
    const val ENGINE_MTU_MODE = "engine_mtu_mode"
    const val ENGINE_MTU_CUSTOM = "engine_mtu_custom"
    const val ENGINE_STACK_MODE = "engine_stack_mode"
    const val ENGINE_MUX_ENABLED = "engine_mux_enabled"
    const val ENGINE_LOG_LEVEL = "engine_log_level"
    const val BYPASS_PRIVATE_NETWORKS = "bypass_private_networks"
    const val HOTSPOT_PROXY_ENABLED = "hotspot_proxy_enabled"
    const val HOTSPOT_PROXY_PORT = "hotspot_proxy_port"
}
