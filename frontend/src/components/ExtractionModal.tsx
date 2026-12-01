"use client";

import { useMemo, useState } from "react";
import { useI18n } from "@/lib/i18n";
import { Modal } from "@/components/Modal";
import { Select } from "@/components/ui";
import type { Periode } from "@/lib/types";

type Mode = "DETAIL" | "CUMUL";
type Perimetre = "province" | "region" | "tout";

const cle = (p: Periode) => p.annee * 12 + p.mois;

/**
 * Extraction des statistiques sur une plage de périodes (de ... à ...), en Excel ou en PDF :
 * détail par mois, ou cumul (somme des mois) par centre et activité.
 * Pour un seul mois en détail, on garde les exports « tableau de saisie » habituels.
 */
export function ExtractionModal({ periodes, periodeInitiale, provinceId, regionId, estProvincial, onClose }: {
  periodes: Periode[];
  periodeInitiale: number;
  provinceId: number | null;
  /** Région proposée comme périmètre (régional : la sienne ; admin : la région filtrée). */
  regionId: string | number | null;
  estProvincial: boolean;
  onClose: () => void;
}) {
  const { t, periodeComplete } = useI18n();
  const [du, setDu] = useState(periodeInitiale);
  const [au, setAu] = useState(periodeInitiale);
  const [mode, setMode] = useState<Mode>("DETAIL");
  const [perimetre, setPerimetre] = useState<Perimetre>(provinceId ? "province" : "tout");

  const chrono = useMemo(() => [...periodes].sort((a, b) => cle(b) - cle(a)), [periodes]);
  const debut = periodes.find((p) => p.id === du);
  const fin = periodes.find((p) => p.id === au);
  const plageValide = !!debut && !!fin && cle(debut) <= cle(fin);

  const filtre = () => {
    if (perimetre === "province" && provinceId) return `&provinceId=${provinceId}`;
    if (perimetre === "region" && regionId) return `&regionId=${regionId}`;
    return "";
  };
  const lien = (format: "pdf" | "xlsx") => du === au && mode === "DETAIL"
    ? `/api/statistiques/export.${format}?periodeId=${du}${filtre()}`
    : `/api/statistiques/extraction.${format}?du=${du}&au=${au}&mode=${mode}${filtre()}`;

  const options: { value: string; label: string }[] = [];
  if (provinceId) options.push({ value: "province", label: t("stats.perimProvince") });
  if (regionId) options.push({ value: "region", label: t("stats.perimRegion") });
  if (!estProvincial) options.push({ value: "tout", label: t("stats.perimTout") });

  const optionsPeriodes = chrono.map((p) => ({ value: p.id, label: periodeComplete(p) }));

  return (
    <Modal titre={t("stats.extraireTitre")} onClose={onClose}>
      <div className="filters-grid">
        <Select id="ex-du" label={t("stats.du")} value={du} onChange={(v) => setDu(Number(v))} options={optionsPeriodes} />
        <Select id="ex-au" label={t("stats.au")} value={au} onChange={(v) => setAu(Number(v))} options={optionsPeriodes} />
      </div>
      <div className="filters-grid">
        <Select id="ex-mode" label={t("stats.mode")} value={mode} onChange={(v) => setMode(v as Mode)}
                options={[{ value: "DETAIL", label: t("stats.modeDetail") }, { value: "CUMUL", label: t("stats.modeCumul") }]} />
        {options.length > 1 && (
          <Select id="ex-perimetre" label={t("stats.perimetre")} value={perimetre} onChange={(v) => setPerimetre(v as Perimetre)} options={options} />
        )}
      </div>
      {!plageValide && <div className="banner bad" role="alert">{t("stats.plageInvalide")}</div>}
      <div className="actions">
        <a className="btn primary" href={plageValide ? lien("xlsx") : undefined} aria-disabled={!plageValide}
           style={plageValide ? undefined : { pointerEvents: "none", opacity: 0.5 }}>{t("stats.exportExcel")}</a>
        <a className="btn" href={plageValide ? lien("pdf") : undefined} aria-disabled={!plageValide}
           style={plageValide ? undefined : { pointerEvents: "none", opacity: 0.5 }}>{t("stats.exportPdf")}</a>
        <button className="btn" type="button" onClick={onClose}>{t("action.fermer")}</button>
      </div>
    </Modal>
  );
}
