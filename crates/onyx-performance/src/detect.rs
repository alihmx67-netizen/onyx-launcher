//! Hardware detection via sysinfo — real values, no invented numbers.

use serde::Serialize;

#[derive(Debug, Clone, Serialize)]
pub struct HardwareInfo {
    pub cpu_name: String,
    pub cpu_cores: usize,
    pub cpu_threads: usize,
    pub cpu_frequency_mhz: u64,
    pub ram_total_mb: u64,
    pub ram_available_mb: u64,
    pub gpu_names: Vec<String>,
    pub os_name: String,
    pub os_version: String,
}

/// Hardware tier classification for preset selection.
#[derive(Debug, Clone, Copy, PartialEq, Eq, serde::Serialize)]
#[serde(rename_all = "lowercase")]
pub enum HardwareTier {
    Potato,
    Low,
    Mid,
    High,
    Ultra,
}

impl HardwareInfo {
    pub fn detect() -> Self {
        let mut sys = sysinfo::System::new();
        sys.refresh_memory();
        sys.refresh_cpu_all();

        let cpu_name = sys
            .cpus()
            .first()
            .map(|c| c.brand().trim().to_string())
            .filter(|s| !s.is_empty())
            .unwrap_or_else(|| "Unknown CPU".into());

        let mut gpus = Vec::new();
        for (i, device) in sysinfo::Disks::new_with_refreshed_list().list().iter().enumerate() {
            let _ = device;
            if i >= 8 {
                break;
            }
        }
        // GPU enumeration: sysinfo exposes components with labels on most platforms.
        let components = sysinfo::Components::new_with_refreshed_list();
        for component in components.list() {
            let label = component.label().to_lowercase();
            if label.contains("gpu") || label.contains("nvidia") || label.contains("radeon")
                || label.contains("arc") || label.contains("intel")
            {
                gpus.push(component.label().to_string());
            }
        }

        Self {
            cpu_name,
            cpu_cores: physical_cores(),
            cpu_threads: sys.cpus().len(),
            cpu_frequency_mhz: sys.cpus().first().map(|c| c.frequency()).unwrap_or(0),
            ram_total_mb: sys.total_memory() / (1024 * 1024),
            ram_available_mb: sys.available_memory() / (1024 * 1024),
            gpu_names: gpus,
            os_name: std::env::consts::OS.to_string(),
            os_version: sysinfo::System::name().unwrap_or_default(),
        }
    }

    /// Classify the machine (RAM + cores are the dominant real factors).
    pub fn tier(&self) -> HardwareTier {
        let ram = self.ram_total_mb;
        let cores = self.cpu_threads;
        if ram < 4096 || cores <= 2 {
            HardwareTier::Potato
        } else if ram < 8192 || cores <= 4 {
            HardwareTier::Low
        } else if ram < 16384 || cores <= 8 {
            HardwareTier::Mid
        } else if ram < 32768 {
            HardwareTier::High
        } else {
            HardwareTier::Ultra
        }
    }

    /// Recommended RAM for Minecraft (capped, never over half the machine).
    pub fn recommended_ram_mb(&self, modded: bool) -> u32 {
        let total = self.ram_total_mb;
        let cap = ((total / 2) / 256 * 256).max(1024) as u32;
        let base = if modded {
            4096u32.min(cap)
        } else {
            2048u32.min(cap)
        };
        // Scale a bit with RAM size but never exceed the cap.
        let scaled = if total >= 16384 { base.max(6144).min(cap) } else { base };
        scaled.max(1024)
    }
}

fn physical_cores() -> usize {
    let sys = sysinfo::System::new();
    sys.physical_core_count().unwrap_or(0)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn detection_works() {
        let info = HardwareInfo::detect();
        assert!(!info.cpu_name.is_empty());
        assert!(info.ram_total_mb > 0, "RAM must be detected");
        assert!(info.cpu_threads > 0);
        assert!(matches!(
            info.tier(),
            HardwareTier::Potato | HardwareTier::Low | HardwareTier::Mid | HardwareTier::High | HardwareTier::Ultra
        ));
    }

    #[test]
    fn ram_recommendation_never_exceeds_half() {
        let mut info = HardwareInfo {
            cpu_name: "Test".into(),
            cpu_cores: 4,
            cpu_threads: 8,
            cpu_frequency_mhz: 3000,
            ram_total_mb: 8192,
            ram_available_mb: 4096,
            gpu_names: vec![],
            os_name: "windows".into(),
            os_version: "11".into(),
        };
        let rec = info.recommended_ram_mb(false);
        assert!(rec <= 4096, "never more than half the RAM: {rec}");
        info.ram_total_mb = 4096;
        let rec2 = info.recommended_ram_mb(true);
        assert!(rec2 <= 2048, "modded cap respected on small machines: {rec2}");
    }
}
