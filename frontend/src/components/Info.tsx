import type { ReactNode } from "react";

/** Une paire libellé / valeur d'une fiche en lecture (un tiret quand la valeur est vide). */
export const Info = ({ label, children }: { label: string; children: ReactNode }) => (
  <div className="info">
    <dt>{label}</dt>
    <dd>{children === null || children === undefined || children === "" || children === false ? "—" : children}</dd>
  </div>
);
