import { ProjectSearch } from "../components/ProjectSearch";
import { useT } from "../i18n";

export default function Shaders() {
  const t = useT();
  return (
    <ProjectSearch
      projectType="shader"
      title={t("nav.shaders")}
      subtitle={t("sub.shaders")}
      noteKey="modrinth.shaders_note"
    />
  );
}
