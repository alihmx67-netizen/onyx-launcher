/** Human-readable loader names used across the launcher UI. */
export function loaderLabel(loader: string): string {
  switch (loader) {
    case "onyx":
      // Legacy records are migrated to Fabric; never show the removed loader.
      return "Fabric";
    case "fabric":
      return "Fabric";
    case "forge":
      return "Forge";
    case "quilt":
      return "Quilt";
    case "vanilla":
      return "Vanilla";
    default:
      return loader;
  }
}
