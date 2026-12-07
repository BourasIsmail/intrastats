"use client";

import { useEffect, useMemo, useState } from "react";
import { api } from "@/lib/api";
import { agreger, derniersMois, resume } from "@/lib/evolution";
import { useI18n } from "@/lib/i18n";
import type { CleTraduction } from "@/lib/i18n/core";
import type { CentreSummary, Evolution } from "@/lib/types";
import { EvolutionChart } from "./EvolutionChart";
import { Modal } from "./Modal";
import { Select } from "./ui";

export function CentreStatistiquesModal({ centre, onClose }: { centre: CentreSummary; onClose: () => void }) {
  const { t, fmt, erreur: messageErreur } = useI18n();
  const [data, setData] = useState<Evolution | null>(null);
  const [erreur, setErreur] = useState<string | null>(null);
  const [activite, setActivite] = useState("");
  const [plage, setPlage] = useState("24");
  const [tableau, setTableau] = useState(false);

  useEffect(() => {
    api<Evolution>(`/api/centres/${centre.id}/evolution`)
      .then(setData)
      .catch((e) => setErreur(messageErreur(e)));
  }, [centre.id, messageErreur]);

  const points = useMemo(
    () => (data ? derniersMois(agreger(data.series, activite ? Number(activite) : null), Number(plage)) : []),
    [data, activite, plage],
  );
  const r = resume(points);
  const libMois = (m: number, a: number) => `${t(`mois.${m}` as CleTraduction)} ${a}`;

  return (
    <Modal titre={t("evo.titre", { centre: centre.nomFr })} large onClose={onClose}>
      {erreur && <div className="banner bad" role="alert">{erreur}</div>}
      {!data && !erreur && <p className="muted">{t("evo.chargement")}</p>}
      {data && data.series.length === 0 && <p className="muted">{t("evo.aucuneDonnee")}</p>}
      {data && data.series.length > 0 && (
        <>
          <div className="filters-grid">
            <Select id="evo-activite" label={t("evo.activite")} value={activite} vide={t("evo.toutes")} onChange={setActivite}
                    options={data.series.map((s) => ({ value: s.activiteId, label: s.activite }))} />
            <Select id="evo-plage" label={t("evo.plage")} value={plage} onChange={setPlage}
                    options={[{ value: "12", label: t("evo.12") }, { value: "24", label: t("evo.24") }, { value: "0", label: t("evo.tout") }]} />
          </div>

          {r && (
            <div className="row" style={{ gap: 24, flexWrap: "wrap" }}>
              <div>
                <div className="muted">{t("evo.dernier", { periode: libMois(r.dernier.mois, r.dernier.annee) })}</div>
                <div style={{ fontSize: 28, fontWeight: 700, textAlign: "start" }} className="num">{fmt(r.dernier.total!)}</div>
              </div>
              {r.variation !== null && (
                <div>
                  <div className="muted">{t("evo.variation")}</div>
                  <div style={{ fontSize: 28, fontWeight: 700, textAlign: "start" }} className="num">
                    {r.variation > 0 ? "+" : ""}{r.variation.toLocaleString("fr-FR", { maximumFractionDigits: 1 })} %
                  </div>
                </div>
              )}
            </div>
          )}

          <div className="actions">
            <button type="button" className={`btn${!tableau ? " primary" : ""}`} aria-pressed={!tableau} onClick={() => setTableau(false)}>{t("evo.vueGraphique")}</button>
            <button type="button" className={`btn${tableau ? " primary" : ""}`} aria-pressed={tableau} onClick={() => setTableau(true)}>{t("evo.vueTableau")}</button>
          </div>

          {points.length === 0 ? (
            <p className="muted">{t("evo.aucuneDonnee")}</p>
          ) : tableau ? (
            <div className="table-wrap" style={{ maxHeight: 340, overflowY: "auto" }}>
              <table className="data">
                <thead><tr><th>{t("evo.colPeriode")}</th><th className="num">{t("evo.total")}</th><th className="num">{t("evo.masculin")}</th><th className="num">{t("evo.feminin")}</th></tr></thead>
                <tbody>
                  {[...points].reverse().map((p) => (
                    <tr key={`${p.annee}-${p.mois}`}>
                      <td>{libMois(p.mois, p.annee)}</td>
                      <td className="num">{p.total === null ? "—" : fmt(p.total)}</td>
                      <td className="num">{p.masculins === null ? "—" : fmt(p.masculins)}</td>
                      <td className="num">{p.feminins === null ? "—" : fmt(p.feminins)}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          ) : (
            <EvolutionChart points={points} />
          )}
          <p className="muted" style={{ fontSize: 13 }}>{t("evo.note")}</p>
        </>
      )}
    </Modal>
  );
}
