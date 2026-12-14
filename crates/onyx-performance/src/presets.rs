//! Performance presets: Potato → Ultra, JVM flag bundles and recommendations.

use serde::{Deserialize, Serialize};

use onyx_launch::args::GcPreset;

/// UI-facing performance mode.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "kebab-case")]
pub enum PerfMode {
    PotatoPc,
    LowEnd,
    Balanced,
    HighPerformance,
    Ultra,
    Custom,
}

/// A complete preset: JVM args + recommended RAM + UI advice.
#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct PerfPreset {
    pub mode: PerfMode,
    pub name_ar: String,
    pub name_en: String,
    pub recommended_ram_mb: u32,
    pub jvm_args: Vec<String>,
    pub notes: Vec<String>,
}

impl PerfPreset {
    /// Build the preset for a mode given real hardware info.
    pub fn build(mode: PerfMode, hardware: &crate::HardwareInfo, modded: bool) -> Self {
        let hardware_cap_mb = (((hardware.ram_total_mb / 2) as u32) / 256 * 256).max(1024);
        let recommended_ram = match mode {
            PerfMode::PotatoPc => hardware.recommended_ram_mb(false).min(2048),
            PerfMode::LowEnd => hardware.recommended_ram_mb(false),
            PerfMode::Balanced => hardware.recommended_ram_mb(modded).max(2048),
            PerfMode::HighPerformance => {
                (hardware.recommended_ram_mb(modded) * 2).clamp(4096, hardware_cap_mb.max(4096))
            }
            PerfMode::Ultra => (hardware.recommended_ram_mb(modded) * 4)
                .clamp(8192, hardware_cap_mb.max(4096)),
            PerfMode::Custom => hardware.recommended_ram_mb(modded),
        };

        let gc = match mode {
            PerfMode::PotatoPc => GcPreset::Potato,
            PerfMode::LowEnd => GcPreset::Low,
            PerfMode::Balanced | PerfMode::Custom => GcPreset::Balanced,
            PerfMode::HighPerformance => GcPreset::High,
            PerfMode::Ultra => GcPreset::Ultra,
        };
        // JVM flags mirror the GC preset flags used at launch (single source of truth).
        let jvm_args = gc.flags(21, recommended_ram);

        let notes = match mode {
            PerfMode::PotatoPc => vec![
                "أقل إعدادات ممكنة: رسوميات خفيفة وتقليل القطع (chunks) إلى 4-6.".into(),
                "أغلق البرامج الخلفية لتحرير الذاكرة.".into(),
            ],
            PerfMode::LowEnd => vec![
                "جيد للأجهزة القديمة: 8-10 chunks ومزامنة VSync مفعّلة.".into(),
            ],
            PerfMode::Balanced => vec!["توازن بين الأداء والجمال.".into()],
            PerfMode::HighPerformance => vec![
                "مناسب للأجهزة المتوسطة-القوية مع مودات الأداء (Sodium/Lithium عند توفرها).".into(),
            ],
            PerfMode::Ultra => vec![
                "زمن استجابة GC منخفض جداً (ZGC) — مناسب للكمبيوترات القوية.".into(),
                "الذاكرة مقيدة بنصف الرام الإجمالي دائماً.".into(),
            ],
            PerfMode::Custom => vec!["إعدادات يدوية — أنت تتحكم بكل شيء.".into()],
        };

        Self {
            mode,
            name_ar: match mode {
                PerfMode::PotatoPc => "بطاطا".into(),
                PerfMode::LowEnd => "ضعيف".into(),
                PerfMode::Balanced => "متوازن".into(),
                PerfMode::HighPerformance => "أداء عالي".into(),
                PerfMode::Ultra => "أقصى أداء".into(),
                PerfMode::Custom => "مخصص".into(),
            },
            name_en: match mode {
                PerfMode::PotatoPc => "Potato PC".into(),
                PerfMode::LowEnd => "Low-End".into(),
                PerfMode::Balanced => "Balanced".into(),
                PerfMode::HighPerformance => "High Performance".into(),
                PerfMode::Ultra => "Ultra".into(),
                PerfMode::Custom => "Custom".into(),
            },
            recommended_ram_mb: recommended_ram,
            jvm_args,
            notes,
        }
    }

    /// Live monitoring snapshot of the game process (CPU/RAM/GPU sampling).
    pub fn sample_process(pid: u32) -> ProcessSample {
        let mut sys = sysinfo::System::new();
        sys.refresh_processes(sysinfo::ProcessesToUpdate::Some(&[sysinfo::Pid::from_u32(pid)]), true);
        if let Some(process) = sys.process(sysinfo::Pid::from_u32(pid)) {
            ProcessSample {
                pid,
                alive: true,
                cpu_percent: process.cpu_usage(),
                ram_mb: process.memory() / (1024 * 1024),
                gpu_percent: None, // per-process GPU needs platform-specific counters; None = honest absence
            }
        } else {
            ProcessSample { pid, alive: false, cpu_percent: 0.0, ram_mb: 0, gpu_percent: None }
        }
    }
}

#[derive(Debug, Clone, Serialize)]
pub struct ProcessSample {
    pub pid: u32,
    pub alive: bool,
    pub cpu_percent: f32,
    pub ram_mb: u64,
    pub gpu_percent: Option<f32>,
}

#[cfg(test)]
mod tests {
    use super::*;

    fn fake_hw(ram: u64) -> crate::HardwareInfo {
        crate::HardwareInfo {
            cpu_name: "Test CPU".into(),
            cpu_cores: 4,
            cpu_threads: 8,
            cpu_frequency_mhz: 3000,
            ram_total_mb: ram,
            ram_available_mb: ram / 2,
            gpu_names: vec![],
            os_name: "windows".into(),
            os_version: "11".into(),
        }
    }

    #[test]
    fn presets_are_complete_and_safe() {
        let hw = fake_hw(16384);
        for mode in [
            PerfMode::PotatoPc,
            PerfMode::LowEnd,
            PerfMode::Balanced,
            PerfMode::HighPerformance,
            PerfMode::Ultra,
        ] {
            let preset = PerfPreset::build(mode, &hw, true);
            assert!(!preset.jvm_args.is_empty());
            assert!(preset.jvm_args.iter().any(|a| a.starts_with("-Xmx")));
            assert!(preset.recommended_ram_mb >= 1024);
            // Never allocate more than half the machine's RAM.
            assert!(
                preset.recommended_ram_mb <= (hw.ram_total_mb / 2).max(1024) as u32,
                "{mode:?} recommends {} MB but the machine only has {} MB",
                preset.recommended_ram_mb,
                hw.ram_total_mb
            );
            assert!(!preset.notes.is_empty());
        }
    }

    #[test]
    fn potato_uses_small_ram() {
        let hw = fake_hw(4096);
        let potato = PerfPreset::build(PerfMode::PotatoPc, &hw, false);
        assert!(potato.recommended_ram_mb <= 2048);
        assert!(potato.jvm_args.iter().any(|a| a.contains("SerialGC")));
    }

    #[test]
    fn process_sample_handles_missing_pid() {
        let sample = PerfPreset::sample_process(999_999_999);
        assert!(!sample.alive);
    }
}
