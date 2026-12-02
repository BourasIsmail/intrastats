import { describe, expect, it } from "vitest";
import { trier } from "./tri";

const lignes = [
  { region: "Rabat", province: "Salé", actives: 5, sans: 1 },
  { region: "Rabat", province: "Kénitra", actives: 5, sans: 0 },
  { region: "Fès", province: "Sefrou", actives: 9, sans: 2 },
  { region: "Rabat", province: "Témara", actives: 2, sans: 2 },
];

describe("trier", () => {
  it("garde l'ordre d'origine sans critère", () => {
    expect(trier(lignes, [{ cle: "", decroissant: false }])).toEqual(lignes);
  });

  it("trie sur une colonne numérique, décroissant", () => {
    expect(trier(lignes, [{ cle: "actives", decroissant: true }]).map((l) => l.actives)).toEqual([9, 5, 5, 2]);
  });

  it("départage les égalités avec une deuxième colonne", () => {
    const r = trier(lignes, [{ cle: "actives", decroissant: true }, { cle: "province", decroissant: false }]);
    expect(r.map((l) => l.province)).toEqual(["Sefrou", "Kénitra", "Salé", "Témara"]);
  });

  it("accepte trois colonnes et ignore les accents pour les textes", () => {
    const r = trier(lignes, [
      { cle: "region", decroissant: false },
      { cle: "sans", decroissant: true },
      { cle: "province", decroissant: false },
    ]);
    expect(r.map((l) => l.province)).toEqual(["Sefrou", "Témara", "Salé", "Kénitra"]);
  });

  it("ne modifie pas le tableau d'origine", () => {
    const copie = [...lignes];
    trier(lignes, [{ cle: "actives", decroissant: false }]);
    expect(lignes).toEqual(copie);
  });
});
