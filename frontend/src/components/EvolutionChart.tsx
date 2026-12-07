"use client";

import { useMemo, useState } from "react";
import { useI18n } from "@/lib/i18n";
import { graduations, type PointMensuel } from "@/lib/evolution";
import type { CleTraduction } from "@/lib/i18n/core";

const W = 720;
const H = 300;
const M = { haut: 16, droite: 92, bas: 34, gauche: 52 };

type Cle = "total" | "masculins" | "feminins";
// Couleurs validées (palette catégorielle, fond clair) + un motif de trait par série pour ne pas reposer sur la couleur seule.
const SERIES: { cle: Cle; libelle: CleTraduction; couleur: string; dash?: string }[] = [
  { cle: "total", libelle: "evo.total", couleur: "#257de0" },
  { cle: "masculins", libelle: "evo.masculin", couleur: "#f47230", dash: "7 4" },
  { cle: "feminins", libelle: "evo.feminin", couleur: "#00b894", dash: "2 4" },
];

export function EvolutionChart({ points }: { points: PointMensuel[] }) {
  const { t, fmt } = useI18n();
  const [actif, setActif] = useState<number | null>(null);

  const geo = useMemo(() => {
    const max = Math.max(0, ...points.map((p) => Math.max(p.total ?? 0, p.masculins ?? 0, p.feminins ?? 0)));
    const ticks = graduations(max);
    const ymax = ticks[ticks.length - 1];
    const iw = W - M.gauche - M.droite;
    const ih = H - M.haut - M.bas;
    const x = (i: number) => M.gauche + (points.length <= 1 ? iw / 2 : (i / (points.length - 1)) * iw);
    const y = (v: number) => M.haut + ih - (v / ymax) * ih;
    return { ticks, x, y, iw, ih };
  }, [points]);

  const libMois = (p: PointMensuel) => `${t(`mois.${p.mois}` as CleTraduction).slice(0, 3)} ${p.annee}`;
  const libMoisLong = (p: PointMensuel) => `${t(`mois.${p.mois}` as CleTraduction)} ${p.annee}`;
  // Étiquettes de l'axe X : une toutes les `pas` positions, pour qu'elles ne se chevauchent pas.
  const pas = Math.max(1, Math.ceil(points.length / 8));

  const chemin = (cle: Cle) => {
    let d = "";
    let levee = true;
    points.forEach((p, i) => {
      const v = p[cle];
      if (v === null) { levee = true; return; }
      d += `${levee ? "M" : "L"}${geo.x(i).toFixed(1)},${geo.y(v).toFixed(1)} `;
      levee = false;
    });
    return d.trim();
  };

  const dernierIdx = (cle: Cle) => {
    for (let i = points.length - 1; i >= 0; i--) if (points[i][cle] !== null) return i;
    return -1;
  };

  const surMouvement = (e: React.PointerEvent<SVGRectElement>) => {
    const r = e.currentTarget.getBoundingClientRect();
    const px = ((e.clientX - r.left) / r.width) * geo.iw;
    const i = points.length <= 1 ? 0 : Math.round((px / geo.iw) * (points.length - 1));
    setActif(Math.min(points.length - 1, Math.max(0, i)));
  };

  const surClavier = (e: React.KeyboardEvent) => {
    if (e.key === "ArrowRight" || e.key === "ArrowLeft") {
      e.preventDefault();
      const delta = e.key === "ArrowRight" ? 1 : -1;
      setActif((a) => Math.min(points.length - 1, Math.max(0, (a ?? (delta > 0 ? -1 : points.length)) + delta)));
    } else if (e.key === "Escape" && actif !== null) {
      e.stopPropagation();
      setActif(null);
    }
  };

  const p = actif !== null ? points[actif] : null;
  // Info-bulle HTML positionnée en % du graphique ; bascule à gauche du repère dans la seconde moitié.
  const pctX = actif !== null ? (geo.x(actif) / W) * 100 : 0;

  return (
    <div className="evo">
      <ul className="evo-legende" aria-label={t("evo.activite")}>
        {SERIES.map((s) => (
          <li key={s.cle}>
            <svg width="28" height="10" aria-hidden="true"><line x1="0" y1="5" x2="28" y2="5" stroke={s.couleur} strokeWidth="2" strokeDasharray={s.dash} strokeLinecap="round" /></svg>
            {t(s.libelle)}
          </li>
        ))}
      </ul>

      <div className="evo-zone">
        <svg
          viewBox={`0 0 ${W} ${H}`}
          role="group"
          tabIndex={0}
          aria-roledescription="graphique"
          aria-label={`${t("evo.axeAlt")}. ${t("evo.aide")}`}
          onKeyDown={surClavier}
          onBlur={() => setActif(null)}
          onPointerLeave={() => setActif(null)}
          className="evo-svg"
        >
          {geo.ticks.map((v) => (
            <g key={v}>
              <line x1={M.gauche} x2={W - M.droite} y1={geo.y(v)} y2={geo.y(v)} stroke="var(--line)" strokeWidth="1" />
              <text x={M.gauche - 8} y={geo.y(v)} textAnchor="end" dominantBaseline="middle" className="evo-tick">{fmt(v)}</text>
            </g>
          ))}
          {points.map((pt, i) => i % pas === 0 ? (
            <text key={i} x={geo.x(i)} y={H - M.bas + 18} textAnchor="middle" className="evo-tick">{libMois(pt)}</text>
          ) : null)}

          {SERIES.map((s) => (
            <g key={s.cle}>
              <path d={chemin(s.cle)} fill="none" stroke={s.couleur} strokeWidth="2" strokeDasharray={s.dash} strokeLinejoin="round" strokeLinecap="round" />
              {points.map((pt, i) => pt[s.cle] !== null && (points.length <= 24 || i === actif) ? (
                <circle key={i} cx={geo.x(i)} cy={geo.y(pt[s.cle]!)} r={i === actif ? 5 : 3} fill={s.couleur} stroke="var(--surface)" strokeWidth="2" />
              ) : null)}
              {(() => {
                const i = dernierIdx(s.cle);
                if (i < 0) return null;
                return <text x={geo.x(i) + 10} y={geo.y(points[i][s.cle]!)} dominantBaseline="middle" className="evo-direct">{fmt(points[i][s.cle]!)}</text>;
              })()}
            </g>
          ))}

          {actif !== null && <line x1={geo.x(actif)} x2={geo.x(actif)} y1={M.haut} y2={H - M.bas} stroke="var(--muted)" strokeWidth="1" strokeDasharray="3 3" />}
          {/* Zone de capture du pointeur : bien plus large que les marques. */}
          <rect x={M.gauche} y={M.haut} width={geo.iw} height={geo.ih} fill="transparent" onPointerMove={surMouvement} onPointerDown={surMouvement} />
        </svg>

        {p && (
          <div className="evo-tip" role="status" style={{ left: `${pctX}%`, transform: pctX > 55 ? "translateX(calc(-100% - 12px))" : "translateX(12px)" }}>
            <strong>{libMoisLong(p)}</strong>
            {SERIES.map((s) => (
              <div key={s.cle} className="evo-tip-ligne">
                <svg width="22" height="8" aria-hidden="true"><line x1="0" y1="4" x2="22" y2="4" stroke={s.couleur} strokeWidth="2" strokeDasharray={s.dash} strokeLinecap="round" /></svg>
                <span className="num">{p[s.cle] === null ? "—" : fmt(p[s.cle]!)}</span>
                <span className="muted">{t(s.libelle)}</span>
              </div>
            ))}
          </div>
        )}
      </div>
    </div>
  );
}
