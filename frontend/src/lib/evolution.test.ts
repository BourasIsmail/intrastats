import { describe, expect, it } from "vitest";
import { agreger, derniersMois, graduations, resume } from "./evolution";

const series = [
  { activiteId: 1, activite: "A", points: [
    { annee: 2025, mois: 11, masculins: 10, feminins: 5 },
    { annee: 2026, mois: 2, masculins: 12, feminins: null },
  ] },
  { activiteId: 2, activite: "B", points: [{ annee: 2025, mois: 11, masculins: 1, feminins: 2 }] },
];

describe("evolution", () => {
  it("additionne les activités et laisse un trou aux mois sans saisie", () => {
    const p = agreger(series, null);
    expect(p).toHaveLength(4);
    expect(p[0]).toMatchObject({ annee: 2025, mois: 11, masculins: 11, feminins: 7, total: 18 });
    expect(p[1].total).toBeNull();
    expect(p[2].total).toBeNull();
    expect(p[3]).toMatchObject({ annee: 2026, mois: 2, total: 12, feminins: null });
  });
  it("filtre par activité", () => {
    expect(agreger(series, 2)).toHaveLength(1);
    expect(agreger(series, 99)).toEqual([]);
  });
  it("garde les n derniers mois", () => {
    expect(derniersMois(agreger(series, null), 2)).toHaveLength(2);
    expect(derniersMois(agreger(series, null), 0)).toHaveLength(4);
  });
  it("calcule la variation entre les deux derniers mois saisis", () => {
    const r = resume(agreger(series, null))!;
    expect(r.dernier.total).toBe(12);
    expect(r.variation).toBeCloseTo(-33.33, 1);
    expect(resume([])).toBeNull();
  });
  it("graduations rondes", () => {
    expect(graduations(0)).toEqual([0, 1]);
    const g = graduations(173);
    expect(g[0]).toBe(0);
    expect(g[g.length - 1]).toBeGreaterThanOrEqual(173);
    expect(graduations(40)).toEqual([0, 10, 20, 30, 40]);
  });
});
