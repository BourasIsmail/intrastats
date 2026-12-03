"use client";

import { useEffect, useMemo, useState } from "react";
import { api } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import { usePeriodes } from "@/lib/hooks";
import { useI18n } from "@/lib/i18n";
import type { CleTraduction } from "@/lib/i18n/core";
import type { Synthese, SyntheseProvince } from "@/lib/types";
import { trier, type CritereTri } from "@/lib/tri";
import { PeriodeChip, Select } from "@/components/ui";

type ColonneProvince = "region" | "province" | "activitesActives" | "activitesASaisir" | "centresSansActivite";

const COLONNES: { cle: ColonneProvince; libelle: CleTraduction; numerique: boolean }[] = [
  { cle: "region", libelle: "dash.colRegion", numerique: false },
  { cle: "province", libelle: "dash.colProvince", numerique: false },
  { cle: "activitesActives", libelle: "dash.colActives", numerique: true },
  { cle: "activitesASaisir", libelle: "dash.colASaisir", numerique: true },
  { cle: "centresSansActivite", libelle: "dash.colSansActivite", numerique: true },
];

export default function TableauDeBordPage() {
  const { user } = useAuth();
  const { t, fmt, periode, periodeComplete, erreur: messageErreur } = useI18n();
  const { periodes, periodeId, setPeriodeId } = usePeriodes();
  const [synthese, setSynthese] = useState<Synthese | null>(null);
  const [erreur, setErreur] = useState<string | null>(null);
  const [tri, setTri] = useState<CritereTri<ColonneProvince>[]>([
    { cle: "region", decroissant: false },
    { cle: "province", decroissant: false },
    { cle: "", decroissant: false },
  ]);

  useEffect(() => {
    if (!periodeId) return;
    setErreur(null);
    api<Synthese>(`/api/tableau-de-bord/synthese?periodeId=${periodeId}`)
      .then(setSynthese)
      .catch((e) => setErreur(messageErreur(e)));
  }, [periodeId, messageErreur]);

  const periodeCourante = periodes.find((p) => p.id === periodeId);
  const provinces = useMemo<SyntheseProvince[]>(() => trier(synthese?.provinces ?? [], tri), [synthese, tri]);

  const changerTri = (i: number, patch: Partial<CritereTri<ColonneProvince>>) =>
    setTri((courant) => courant.map((c, j) => (j === i ? { ...c, ...patch } : c)));

  const cartes = synthese?.cartes;

  return (
    <>
      <div className="page-head">
        <div>
          <h1>{t("nav.tableauDeBord")}</h1>
          <div className="sub">
            {periodeCourante && <PeriodeChip ouverte={periodeCourante.statut === "OUVERTE"} />}
            {periodeCourante && <span>{periode(periodeCourante)}</span>}
          </div>
        </div>
        <Select id="periode" label={t("stats.periode")} value={periodeId ?? ""} onChange={(v) => setPeriodeId(Number(v))}
                options={periodes.map((p) => ({ value: p.id, label: periodeComplete(p) }))} />
      </div>

      {erreur && <div className="banner bad" role="alert">{erreur}</div>}
      {periodes.length === 0 && (
        <div className="banner info">{t("dash.aucunePeriode")}{user?.role === "ADMIN" ? ` ${t("dash.creerPeriode")}` : ""}</div>
      )}

      {cartes && (
        <section className="grid-kpi" style={{ gridTemplateColumns: "repeat(auto-fit, minmax(240px, 1fr))" }}>
          <div className="card kpi">
            <span className="label">{t("dash.carteBeneficiaires")}</span>
            <span className="value">{fmt(cartes.beneficiaires)}</span>
            <span className="note">
              {t("dash.masculin")} : <strong>{fmt(cartes.masculins)}</strong> · {t("dash.feminin")} : <strong>{fmt(cartes.feminins)}</strong>
            </span>
          </div>
          <div className="card kpi">
            <span className="label">{t("dash.carteActivitesActives")}</span>
            <span className="value">{fmt(cartes.activitesActives)}</span>
          </div>
          <div className="card kpi">
            <span className="label">{t("dash.carteActivitesASaisir")}</span>
            <span className="value">{fmt(cartes.activitesASaisir)}</span>
            <span className="note">{t("dash.carteSurActives", { n: fmt(cartes.activitesActives) })}</span>
          </div>
        </section>
      )}

      {synthese && (
        <section className="card">
          <h2 style={{ marginBottom: 8 }}>{t("dash.tabProvinces")}</h2>
          {user?.role !== "PROVINCIAL" && (
          <div className="tri-grid">
            {tri.map((c, i) => (
              <div className="row tri-ligne" key={i}>
                <Select id={`tri-${i}`} label={i === 0 ? t("dash.trierPar") : t("dash.puisPar")} value={c.cle}
                        vide={t("dash.aucunTri")} onChange={(v) => changerTri(i, { cle: v as ColonneProvince | "" })}
                        options={COLONNES.map((k) => ({ value: k.cle, label: t(k.libelle) }))} />
                <Select id={`sens-${i}`} label="↕" value={c.decroissant ? "desc" : "asc"}
                        onChange={(v) => changerTri(i, { decroissant: v === "desc" })}
                        options={[{ value: "asc", label: t("dash.croissant") }, { value: "desc", label: t("dash.decroissant") }]} />
              </div>
            ))}
          </div>
          )}
          <div className="table-wrap">
            <table className="data">
              <thead>
                <tr>
                  {COLONNES.map((k) => <th key={k.cle} className={k.numerique ? "num" : undefined}>{t(k.libelle)}</th>)}
                </tr>
              </thead>
              <tbody>
                {provinces.map((p) => (
                  <tr key={p.provinceId}>
                    <td className="muted">{p.region}</td>
                    <td><strong>{p.province}</strong></td>
                    <td className="num">{fmt(p.activitesActives)}</td>
                    <td className="num">{fmt(p.activitesASaisir)}</td>
                    <td className="num">{fmt(p.centresSansActivite)}</td>
                  </tr>
                ))}
                {provinces.length === 0 && <tr><td colSpan={5} className="muted">{t("dash.aucuneProvince")}</td></tr>}
              </tbody>
            </table>
          </div>
        </section>
      )}

      {synthese && (
        <section className="card">
          <h2 style={{ marginBottom: 8 }}>{t("dash.tabRestitution")}</h2>
          <div className="table-wrap">
            <table className="data resto">
              <thead>
                <tr>
                  <th>{t("dash.colCategorie")}</th><th className="num">{t("dash.colCentres")}</th>
                  <th className="num">{t("dash.masculin")}</th><th className="num">{t("dash.feminin")}</th><th className="num">{t("dash.colTotal")}</th>
                </tr>
              </thead>
              <tbody>
                {synthese.groupes.map((g) => (
                  <GroupeLignes key={g.nom} g={g} fmt={fmt} />
                ))}
                {synthese.groupes.length === 0 && <tr><td colSpan={5} className="muted">{t("dash.aucuneActivite")}</td></tr>}
                {synthese.groupes.length > 0 && (
                  <tr className="resto-total">
                    <td>{t("dash.totalGeneral")}</td>
                    <td className="num">{fmt(synthese.centresTotal)}</td>
                    <td className="num">{fmt(synthese.masculinsTotal)}</td>
                    <td className="num">{fmt(synthese.femininsTotal)}</td>
                    <td className="num">{fmt(synthese.total)}</td>
                  </tr>
                )}
              </tbody>
            </table>
          </div>
          <p className="muted" style={{ marginTop: 8, fontSize: 12 }}>{t("dash.centresNote")}</p>
        </section>
      )}
    </>
  );
}

function GroupeLignes({ g, fmt }: { g: Synthese["groupes"][number]; fmt: (n: number) => string }) {
  return (
    <>
      <tr className="resto-groupe">
        <td>{g.nom}</td>
        <td className="num">{fmt(g.centres)}</td>
        <td className="num">{fmt(g.masculins)}</td>
        <td className="num">{fmt(g.feminins)}</td>
        <td className="num">{fmt(g.total)}</td>
      </tr>
      {g.lignes.map((l) => (
        <tr key={l.nom}>
          <td className="resto-ligne">{l.nom}</td>
          <td className="num">{fmt(l.centres)}</td>
          <td className="num">{fmt(l.masculins)}</td>
          <td className="num">{fmt(l.feminins)}</td>
          <td className="num">{fmt(l.total)}</td>
        </tr>
      ))}
    </>
  );
}
