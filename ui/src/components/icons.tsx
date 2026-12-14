import type { CSSProperties, ReactNode } from "react";

export interface IconProps {
  size?: number;
  className?: string;
  style?: CSSProperties;
}

interface SvgProps extends IconProps {
  children: ReactNode;
}

function Svg({ size = 18, className, style, children }: SvgProps) {
  return (
    <svg
      width={size}
      height={size}
      viewBox="0 0 24 24"
      fill="none"
      stroke="currentColor"
      strokeWidth={1.8}
      strokeLinecap="round"
      strokeLinejoin="round"
      className={className}
      style={style}
      aria-hidden="true"
    >
      {children}
    </svg>
  );
}

export const HomeIcon = (p: IconProps) => (
  <Svg {...p}>
    <path d="M3 10.5 12 3l9 7.5" />
    <path d="M5.5 9.5V21h13V9.5" />
    <path d="M9.5 21v-6h5v6" />
  </Svg>
);

export const PlayIcon = (p: IconProps) => (
  <Svg {...p}>
    <path d="M8 5.5v13l10.5-6.5z" fill="currentColor" stroke="none" />
  </Svg>
);

export const PlayOutlineIcon = (p: IconProps) => (
  <Svg {...p}>
    <path d="M8 5.5v13l10.5-6.5z" />
  </Svg>
);

export const StopIcon = (p: IconProps) => (
  <Svg {...p}>
    <rect x="6.5" y="6.5" width="11" height="11" rx="2" fill="currentColor" stroke="none" />
  </Svg>
);

export const VersionsIcon = (p: IconProps) => (
  <Svg {...p}>
    <path d="M12 3 2 8.5 12 14l10-5.5L12 3z" />
    <path d="M2 13.5 12 19l10-5.5" />
    <path d="M2 18 12 23l10-5" opacity={0.45} />
  </Svg>
);

export const InstancesIcon = (p: IconProps) => (
  <Svg {...p}>
    <rect x="3" y="3" width="7.5" height="7.5" rx="1.5" />
    <rect x="13.5" y="3" width="7.5" height="7.5" rx="1.5" />
    <rect x="3" y="13.5" width="7.5" height="7.5" rx="1.5" />
    <rect x="13.5" y="13.5" width="7.5" height="7.5" rx="1.5" />
  </Svg>
);

export const ModsIcon = (p: IconProps) => (
  <Svg {...p}>
    <path d="M5.5 3.5h4v1.8a2.2 2.2 0 1 0 0 4.2v1.8h-4v3.2h1.8a2.2 2.2 0 1 1 4.2 0v1.8h-6v-4.2H3.7a2.2 2.2 0 1 1 0-4.2h1.8z" />
    <path d="M13 10.5h5.5v3h1.6a2.2 2.2 0 1 1 0 4.4h-1.6v2.6H13v-2.6h-1.6a2.2 2.2 0 1 1 0-4.4H13z" opacity={0.6} />
  </Svg>
);

export const ModrinthIcon = (p: IconProps) => (
  <Svg {...p}>
    <circle cx="12" cy="12" r="9" />
    <path d="M15.2 8.8l-2.1 5-4.3 1.4 2.1-5z" fill="currentColor" stroke="none" />
  </Svg>
);

export const ModpacksIcon = (p: IconProps) => (
  <Svg {...p}>
    <path d="M21 8l-9-4.5L3 8v8l9 4.5L21 16z" />
    <path d="M3 8l9 4.5L21 8" />
    <path d="M12 12.5V21" />
    <path d="M7.5 5.75l9 4.5" opacity={0.6} />
  </Svg>
);

export const ServersIcon = (p: IconProps) => (
  <Svg {...p}>
    <rect x="3" y="4" width="18" height="5" rx="1.5" />
    <rect x="3" y="10.5" width="18" height="5" rx="1.5" />
    <rect x="3" y="17" width="18" height="4" rx="1.5" />
    <path d="M6.2 6.5h.01M6.2 13h.01M6.2 19h.01" strokeWidth={2.4} />
  </Svg>
);

export const MarketplaceIcon = (p: IconProps) => (
  <Svg {...p}>
    <path d="M5.5 7.5h13l1 13h-15z" />
    <path d="M9 7.5V7a3 3 0 0 1 6 0v.5" />
  </Svg>
);

export const CodeIcon = (p: IconProps) => (
  <Svg {...p}>
    <path d="M8 8l-4.5 4L8 16" />
    <path d="M16 8l4.5 4L16 16" />
    <path d="M13.5 4.5l-3 15" />
  </Svg>
);

export const AcademyIcon = (p: IconProps) => (
  <Svg {...p}>
    <path d="M2.5 9.5 12 5l9.5 4.5L12 14z" />
    <path d="M6 11.8V16c0 1.6 2.7 3 6 3s6-1.4 6-3v-4.2" />
    <path d="M21.5 9.5v5" />
  </Svg>
);

export const PerfIcon = (p: IconProps) => (
  <Svg {...p}>
    <path d="M4 16a8 8 0 1 1 16 0" />
    <path d="M12 16l4-5.5" />
    <path d="M2.5 20h19" />
  </Svg>
);

export const JavaIcon = (p: IconProps) => (
  <Svg {...p}>
    <path d="M4.5 9h12v4.5a4 4 0 0 1-4 4h-4a4 4 0 0 1-4-4z" />
    <path d="M16.5 10h1.6a2.3 2.3 0 0 1 0 4.6h-1.6" />
    <path d="M7.5 3.5v2.6M10.5 2.5v3.6M13.5 3.5v2.6" />
  </Svg>
);

export const DiagnosticsIcon = (p: IconProps) => (
  <Svg {...p}>
    <path d="M2.5 13.5h4l2-5.5 4 10 2-5.5h7" />
  </Svg>
);

export const AccountIcon = (p: IconProps) => (
  <Svg {...p}>
    <circle cx="12" cy="8" r="4" />
    <path d="M4.5 21c.5-3.8 3.6-6 7.5-6s7 2.2 7.5 6" />
  </Svg>
);

export const SettingsIcon = (p: IconProps) => (
  <Svg {...p}>
    <path d="M4 7h16M4 12h16M4 17h16" />
    <circle cx="9" cy="7" r="2" fill="currentColor" stroke="none" />
    <circle cx="15" cy="12" r="2" fill="currentColor" stroke="none" />
    <circle cx="7" cy="17" r="2" fill="currentColor" stroke="none" />
  </Svg>
);

export const InfoIcon = (p: IconProps) => (
  <Svg {...p}>
    <circle cx="12" cy="12" r="9" />
    <path d="M12 8h.01" strokeWidth={2.6} />
    <path d="M12 11.5V16" />
  </Svg>
);

export const DownloadsIcon = (p: IconProps) => (
  <Svg {...p}>
    <path d="M12 3v11" />
    <path d="M7.5 10.5 12 15l4.5-4.5" />
    <path d="M4 20h16" />
  </Svg>
);

export const LoadersIcon = (p: IconProps) => (
  <Svg {...p}>
    <path d="M9 2.5V8M15 2.5V8" />
    <path d="M6 8h12v3.5a6 6 0 0 1-12 0z" />
    <path d="M12 17.5V22" />
  </Svg>
);

export const ResourcePacksIcon = (p: IconProps) => (
  <Svg {...p}>
    <rect x="3" y="3" width="18" height="18" rx="2.5" />
    <circle cx="8.5" cy="8.5" r="1.6" />
    <path d="M21 15.5l-5.5-5.5L5 20.5" />
  </Svg>
);

export const ShadersIcon = (p: IconProps) => (
  <Svg {...p}>
    <circle cx="12" cy="12" r="4" />
    <path d="M12 2.5v3M12 18.5v3M2.5 12h3M18.5 12h3M5.3 5.3l2.1 2.1M16.6 16.6l2.1 2.1M18.7 5.3l-2.1 2.1M7.4 16.6l-2.1 2.1" />
  </Svg>
);

export const SkinsIcon = (p: IconProps) => (
  <Svg {...p}>
    <path d="M9 3.5h6l1.2 2.6 4.3 2.2-2.2 3.6-2.3-1.2V21H7V10.7l-2.3 1.2-2.2-3.6 4.3-2.2z" />
  </Svg>
);

export const CapesIcon = (p: IconProps) => (
  <Svg {...p}>
    <path d="M6 21.5V3" />
    <path d="M6 4.5h12l-2.5 4.5L18 13.5H6" />
  </Svg>
);

export const MultiplayerIcon = (p: IconProps) => (
  <Svg {...p}>
    <circle cx="12" cy="12" r="9" />
    <path d="M3 12h18" />
    <path d="M12 3c3.2 2.6 3.2 15.4 0 18-3.2-2.6-3.2-15.4 0-18z" />
  </Svg>
);

export const SearchIcon = (p: IconProps) => (
  <Svg {...p}>
    <circle cx="11" cy="11" r="6.5" />
    <path d="M16 16l4.5 4.5" />
  </Svg>
);

export const RefreshIcon = (p: IconProps) => (
  <Svg {...p}>
    <path d="M3.5 12a8.5 8.5 0 0 1 14.7-5.8L20.5 8.5" />
    <path d="M20.5 3.5v5h-5" />
    <path d="M20.5 12a8.5 8.5 0 0 1-14.7 5.8L3.5 15.5" />
    <path d="M3.5 20.5v-5h5" />
  </Svg>
);

export const PlusIcon = (p: IconProps) => (
  <Svg {...p}>
    <path d="M12 5v14M5 12h14" />
  </Svg>
);

export const TrashIcon = (p: IconProps) => (
  <Svg {...p}>
    <path d="M4 7h16" />
    <path d="M9.5 7V4.5h5V7" />
    <path d="M6.5 7l1 13.5h9l1-13.5" />
    <path d="M10 10.5v6.5M14 10.5v6.5" />
  </Svg>
);

export const CopyIcon = (p: IconProps) => (
  <Svg {...p}>
    <rect x="9" y="9" width="11" height="11" rx="2" />
    <path d="M5 15V5a2 2 0 0 1 2-2h10" />
  </Svg>
);

export const ExternalIcon = (p: IconProps) => (
  <Svg {...p}>
    <path d="M14 4h6v6" />
    <path d="M20 4l-9.5 9.5" />
    <path d="M20 14.5V19a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1V5a1 1 0 0 1 1-1h4.5" />
  </Svg>
);

export const CheckIcon = (p: IconProps) => (
  <Svg {...p}>
    <path d="M4 12.5l5 5L20 6.5" />
  </Svg>
);

export const XIcon = (p: IconProps) => (
  <Svg {...p}>
    <path d="M6 6l12 12M18 6L6 18" />
  </Svg>
);

export const SunIcon = (p: IconProps) => (
  <Svg {...p}>
    <circle cx="12" cy="12" r="4" />
    <path d="M12 2.5v2.5M12 19v2.5M2.5 12H5M19 12h2.5M4.9 4.9l1.8 1.8M17.3 17.3l1.8 1.8M19.1 4.9l-1.8 1.8M6.7 17.3l-1.8 1.8" />
  </Svg>
);

export const MoonIcon = (p: IconProps) => (
  <Svg {...p}>
    <path d="M20.5 13.5A8.5 8.5 0 1 1 10.5 3.5a7 7 0 0 0 10 10z" />
  </Svg>
);

export const TerminalIcon = (p: IconProps) => (
  <Svg {...p}>
    <rect x="3" y="4" width="18" height="16" rx="2" />
    <path d="M7 9.5l3 3-3 3" />
    <path d="M12.5 15.5H17" />
  </Svg>
);

export const AlertIcon = (p: IconProps) => (
  <Svg {...p}>
    <path d="M12 3 2.5 21h19z" />
    <path d="M12 9.5V15" />
    <path d="M12 18h.01" strokeWidth={2.6} />
  </Svg>
);

export const BackIcon = (p: IconProps) => (
  <Svg {...p}>
    <path d="M19 12H5" />
    <path d="M11 6l-6 6 6 6" />
  </Svg>
);

export const ChevronDownIcon = (p: IconProps) => (
  <Svg {...p}>
    <path d="M6 9.5l6 6 6-6" />
  </Svg>
);

export const EditIcon = (p: IconProps) => (
  <Svg {...p}>
    <path d="M4 20h4.5L20 8.5a2.1 2.1 0 0 0-3-3L4.5 17z" />
    <path d="M13.5 6.5l3 3" />
  </Svg>
);

export const ShieldIcon = (p: IconProps) => (
  <Svg {...p}>
    <path d="M12 3l7.5 2.8v5.7c0 4.8-3.2 7.9-7.5 9.5-4.3-1.6-7.5-4.7-7.5-9.5V5.8z" />
  </Svg>
);

export const CpuIcon = (p: IconProps) => (
  <Svg {...p}>
    <rect x="6" y="6" width="12" height="12" rx="2" />
    <rect x="10" y="10" width="4" height="4" />
    <path d="M9 2.5V6M15 2.5V6M9 18v3.5M15 18v3.5M2.5 9H6M2.5 15H6M18 9h3.5M18 15h3.5" />
  </Svg>
);

export const FolderIcon = (p: IconProps) => (
  <Svg {...p}>
    <path d="M3 6.5h6l2 2.5h10v10a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1z" />
  </Svg>
);

export const ClockIcon = (p: IconProps) => (
  <Svg {...p}>
    <circle cx="12" cy="12" r="9" />
    <path d="M12 7v5l3.5 2" />
  </Svg>
);

export const GlobeIcon = MultiplayerIcon;

export const MoreIcon = (p: IconProps) => (
  <Svg {...p}>
    <circle cx="5.5" cy="12" r="1.4" fill="currentColor" stroke="none" />
    <circle cx="12" cy="12" r="1.4" fill="currentColor" stroke="none" />
    <circle cx="18.5" cy="12" r="1.4" fill="currentColor" stroke="none" />
  </Svg>
);

export const PaletteIcon = (p: IconProps) => (
  <Svg {...p}>
    <path d="M12 3a9 9 0 1 0 0 18c1.3 0 2-.9 2-1.9 0-.6-.3-1-.6-1.4-.3-.4-.5-.7-.5-1.2 0-1 .8-1.8 1.9-1.8H16a5 5 0 0 0 5-5c0-3.8-4-6.7-9-6.7z" />
    <circle cx="7.6" cy="10.8" r="1.1" fill="currentColor" stroke="none" />
    <circle cx="10.6" cy="7.3" r="1.1" fill="currentColor" stroke="none" />
    <circle cx="15" cy="7.6" r="1.1" fill="currentColor" stroke="none" />
  </Svg>
);

export const MonitorIcon = (p: IconProps) => (
  <Svg {...p}>
    <rect x="3" y="4" width="18" height="12.5" rx="2.2" />
    <path d="M9 20.5h6M12 16.5v4" />
  </Svg>
);

export const PackageIcon = (p: IconProps) => (
  <Svg {...p}>
    <path d="M12 3 3.5 7.3v9.4L12 21l8.5-4.3V7.3z" />
    <path d="M3.5 7.3 12 11.6l8.5-4.3M12 11.6V21" />
    <path d="M7.75 5.15l8.5 4.3" opacity={0.6} />
  </Svg>
);

export const BookIcon = (p: IconProps) => (
  <Svg {...p}>
    <path d="M4 5.5A2 2 0 0 1 6 3.5h5v17H6a2 2 0 0 0-2 2z" />
    <path d="M20 5.5a2 2 0 0 0-2-2h-5v17h5a2 2 0 0 1 2 2z" />
  </Svg>
);

export const DownloadIcon = (p: IconProps) => (
  <Svg {...p}>
    <path d="M12 4v10.5M7.5 11 12 15.5 16.5 11" />
    <path d="M4.5 19.5h15" />
  </Svg>
);

export const KeyIcon = (p: IconProps) => (
  <Svg {...p}>
    <circle cx="8" cy="15.5" r="4" />
    <path d="M10.8 12.7 20 3.5M16 7.5l3 3M13.5 10l2 2" />
  </Svg>
);

export const ChevronLeftIcon = (p: IconProps) => (
  <Svg {...p}>
    <path d="M15 5.5 8.5 12l6.5 6.5" />
  </Svg>
);

export const ImageIcon = (p: IconProps) => (
  <Svg {...p}>
    <rect x="3" y="4" width="18" height="16" rx="2.5" />
    <circle cx="8.5" cy="9.5" r="1.6" />
    <path d="M21 15.5 15.5 10 6 20" />
  </Svg>
);

export const UserPlusIcon = (p: IconProps) => (
  <Svg {...p}>
    <circle cx="10" cy="8" r="3.6" />
    <path d="M3.5 20c.5-3.4 3.1-5.4 6.5-5.4 1.2 0 2.3.3 3.2.8" />
    <path d="M18 14.5v6M15 17.5h6" />
  </Svg>
);

export const LogoutIcon = (p: IconProps) => (
  <Svg {...p}>
    <path d="M14 4.5H7a2 2 0 0 0-2 2v11a2 2 0 0 0 2 2h7" />
    <path d="M10.5 12H21M17 8l4 4-4 4" />
  </Svg>
);
