import { ProjectSearch } from "../components/ProjectSearch";
import { useT } from "../i18n";

export default function ResourcePacks() {
  const t = useT();
  return (
    <ProjectSearch
      projectType="resourcepack"
      title={t("nav.resourcepacks")}
      subtitle={t("sub.resourcepacks")}
      noteKey="modrinth.resourcepacks_note"
    />
  );
}
