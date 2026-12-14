//! ONYX Launcher — Tauri shell entry.

mod commands;

#[cfg_attr(mobile, tauri::mobile_entry_point)]
pub fn run() {
    tauri::Builder::default()
        .plugin(tauri_plugin_shell::init())
        .plugin(tauri_plugin_updater::Builder::new().build())
        .setup(|app| {
            // Logging to the ONYX data dir as early as possible.
            let paths = onyx_core::OnyxPaths::detect();
            let _ = paths.ensure_all();
            onyx_core::logging::init(&paths.latest_log());
            tracing::info!("ONYX Launcher starting — v{}", onyx_core::APP_VERSION);
            Ok(())
        })
        .manage(commands::init_state())
        .invoke_handler(tauri::generate_handler![
            commands::app_info,
            commands::settings_get,
            commands::settings_set,
            commands::update_check,
            commands::update_install,
            commands::update_feed_set,
            commands::versions_list,
            commands::versions_installed,
            commands::versions_install,
            commands::java_list,
            commands::java_install,
            commands::instances_list,
            commands::instances_create,
            commands::fabric_versions_list,
            commands::instances_delete,
            commands::instances_clone,
            commands::instances_update,
            commands::instances_export,
            commands::instances_import,
            commands::instances_backup,
            commands::instances_restore,
            commands::launch_instance,
            commands::launch_cancel,
            commands::accounts_list,
            commands::accounts_refresh,
            commands::accounts_offline_add,
            commands::accounts_switch,
            commands::accounts_remove,
            commands::ms_auth_status,
            commands::ms_auth_start,
            commands::ms_auth_poll,
            commands::mods_list,
            commands::mods_toggle,
            commands::mods_remove,
            commands::mods_conflicts,
            commands::mods_install_file,
            commands::mods_catalog,
            commands::mods_catalog_install,
            commands::modrinth_search,
            commands::modrinth_project,
            commands::modrinth_versions,
            commands::modrinth_install,
            commands::modrinth_modpack_install,
            commands::servers_list,
            commands::servers_create,
            commands::servers_accept_eula,
            commands::servers_start,
            commands::servers_stop,
            commands::servers_command,
            commands::servers_backup,
            commands::performance_hardware,
            commands::performance_presets,
            commands::performance_apply,
            commands::diagnostics_analyze,
            commands::diagnostics_repair,
            commands::store_status,
            commands::store_products,
            commands::sdk_init,
            commands::sdk_validate,
            commands::sdk_build,
            commands::client_state_get,
            commands::client_state_patch,
            commands::client_theme_set,
            commands::client_module_toggle,
            commands::client_hud_element_toggle,
            commands::ms_client_id_set,
            commands::ms_client_id_get,
            commands::ms_live_auth_start,
            commands::ms_live_auth_finish,
        ])
        .run(tauri::generate_context!())
        .expect("error while running ONYX Launcher");
}
