import { ProjectSearch } from "../components/ProjectSearch";
import { useT } from "../i18n";

export default function Modrinth() {
  const t = useT();
  return (
    <ProjectSearch
      projectType="mod"
      title={t("nav.modrinth")}
      subtitle={t("sub.modrinth")}
      showSafety
    />
  );
}
