package ma.entraide.intranet.statistique;

import ma.entraide.intranet.common.BusinessException;
import ma.entraide.intranet.periode.Periode;
import ma.entraide.intranet.periode.PeriodeRepository;
import ma.entraide.intranet.security.CurrentUser;
import ma.entraide.intranet.territoire.Province;
import ma.entraide.intranet.territoire.Region;
import ma.entraide.intranet.territoire.RegionRepository;
import ma.entraide.intranet.territoire.ScopeService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Date;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Chiffres du tableau de bord pour une période, dans le périmètre de l'utilisateur.
 * Une activité compte pour la période si elle fonctionnait pendant au moins un jour du mois, ou si des chiffres
 * existent déjà pour ce mois (même règle que le tableau de saisie). Elle « reste à saisir » tant qu'il n'y a pas de
 * ligne de statistique avec garçons et filles renseignés (sauf centre déclaré non actif ce mois-là).
 */
@Service
public class SyntheseService {

    public record Cartes(long beneficiaires, long masculins, long feminins, int activitesActives, int activitesASaisir) {}

    public record LigneProvince(Long provinceId, String region, String province, int activitesActives,
                                int activitesASaisir, int centresSansActivite) {}

    public record LigneActivite(String nom, int centres, long masculins, long feminins, long total) {}

    public record Groupe(String nom, int centres, long masculins, long feminins, long total, List<LigneActivite> lignes) {}

    public record Synthese(Long periodeId, String periodeLibelle, Cartes cartes, List<LigneProvince> provinces,
                           List<Groupe> groupes, int centresTotal, long masculinsTotal, long femininsTotal, long total) {}

    private static final String ACTIVE = "(ca.date_ouverture <= ? AND (ca.date_cessation IS NULL OR ca.date_cessation >= ?))";

    private final JdbcTemplate jdbc;
    private final PeriodeRepository periodes;
    private final ScopeService scope;
    private final RegionRepository regions;

    public SyntheseService(JdbcTemplate jdbc, PeriodeRepository periodes, ScopeService scope, RegionRepository regions) {
        this.jdbc = jdbc;
        this.periodes = periodes;
        this.scope = scope;
        this.regions = regions;
    }

    private static String in(int n) {
        return "(" + "?,".repeat(n - 1) + "?)";
    }

    @Transactional(readOnly = true)
    public Synthese synthese(CurrentUser user, Long periodeId) {
        Periode periode = periodes.findById(periodeId).orElseThrow(() -> BusinessException.notFound("Période introuvable"));
        List<Province> visibles = scope.visibleProvinces(user);
        if (visibles.isEmpty()) {
            return new Synthese(periode.getId(), SaisieService.libelle(periode), new Cartes(0, 0, 0, 0, 0),
                    List.of(), List.of(), 0, 0, 0, 0);
        }
        Date debut = Date.valueOf(periode.debut());
        Date fin = Date.valueOf(periode.fin());
        List<Long> ids = visibles.stream().map(Province::getId).toList();
        String provinces = in(ids.size());

        // Activités de la période : jointures communes aux trois restitutions.
        String base = " FROM centre_activite ca"
                + " JOIN centre c ON c.id = ca.centre_id"
                + " JOIN activite a ON a.id = ca.activite_id"
                + " JOIN activite_categorie k ON k.id = a.categorie_id"
                + " JOIN axe x ON x.id = k.axe_id"
                + " LEFT JOIN statistique s ON s.centre_activite_id = ca.id AND s.periode_id = ?"
                + " WHERE c.province_id IN " + provinces + " AND (" + ACTIVE + " OR s.id IS NOT NULL) ";
        String reste = "(s.id IS NULL OR (s.etat_centre = 'ACTIF' AND (s.masculins IS NULL OR s.feminins IS NULL)))";
        List<Object> args = new ArrayList<>();
        args.add(periode.getId());
        args.addAll(ids);
        args.add(fin);
        args.add(debut);
        Object[] a = args.toArray();

        // Cartes.
        Cartes cartes = jdbc.queryForObject(
                "SELECT COALESCE(SUM(s.masculins), 0), COALESCE(SUM(s.feminins), 0), COUNT(*),"
                        + " COALESCE(SUM(CASE WHEN " + reste + " THEN 1 ELSE 0 END), 0)" + base,
                (rs, n) -> new Cartes(rs.getLong(1) + rs.getLong(2), rs.getLong(1), rs.getLong(2), rs.getInt(3), rs.getInt(4)), a);

        // Par province.
        Map<Long, int[]> parProvince = new LinkedHashMap<>();
        jdbc.query("SELECT c.province_id, COUNT(*), COALESCE(SUM(CASE WHEN " + reste + " THEN 1 ELSE 0 END), 0)"
                + base + " GROUP BY c.province_id", rs -> {
            parProvince.put(rs.getLong(1), new int[]{rs.getInt(2), rs.getInt(3)});
        }, a);
        // Centres ouverts sans aucune activité en cours sur la période.
        List<Object> argsSans = new ArrayList<>(ids);
        argsSans.add(fin);
        argsSans.add(debut);
        Map<Long, Integer> sans = new LinkedHashMap<>();
        jdbc.query("SELECT c.province_id, COUNT(*) FROM centre c WHERE c.province_id IN " + provinces
                + " AND c.date_fermeture IS NULL AND NOT EXISTS (SELECT 1 FROM centre_activite ca WHERE ca.centre_id = c.id AND "
                + ACTIVE + ") GROUP BY c.province_id", rs -> {
            sans.put(rs.getLong(1), rs.getInt(2));
        }, argsSans.toArray());

        Map<Long, String> nomsRegions = regions.findAll().stream().collect(Collectors.toMap(Region::getId, Region::getNomFr));
        List<LigneProvince> lignesProvinces = visibles.stream()
                .map(p -> {
                    int[] v = parProvince.getOrDefault(p.getId(), new int[]{0, 0});
                    return new LigneProvince(p.getId(), nomsRegions.getOrDefault(p.getRegionId(), ""), p.getNomFr(),
                            v[0], v[1], sans.getOrDefault(p.getId(), 0));
                })
                .sorted(Comparator.comparing(LigneProvince::region).thenComparing(LigneProvince::province))
                .toList();

        // Par axe puis par catégorie d'activité (regroupées par nom : certains noms existent sous plusieurs axes).
        record Cle(String axe, String categorie) {}
        Map<Cle, long[]> lignes = new LinkedHashMap<>();   // [masculins, féminins, activités]
        jdbc.query("SELECT x.nom, k.nom, COALESCE(SUM(s.masculins), 0), COALESCE(SUM(s.feminins), 0)" + base
                + " GROUP BY x.nom, k.nom ORDER BY x.nom, k.nom", rs -> {
            lignes.put(new Cle(rs.getString(1), rs.getString(2)), new long[]{rs.getLong(3), rs.getLong(4)});
        }, a);
        // Nombres de centres distincts : une requête par niveau (la somme des lignes n'est pas le total du groupe).
        Map<Cle, Integer> centresLigne = new LinkedHashMap<>();
        jdbc.query("SELECT x.nom, k.nom, COUNT(DISTINCT c.id)" + base + " GROUP BY x.nom, k.nom", rs -> {
            centresLigne.put(new Cle(rs.getString(1), rs.getString(2)), rs.getInt(3));
        }, a);
        Map<String, Integer> centresGroupe = new LinkedHashMap<>();
        jdbc.query("SELECT x.nom, COUNT(DISTINCT c.id)" + base + " GROUP BY x.nom", rs -> {
            centresGroupe.put(rs.getString(1), rs.getInt(2));
        }, a);
        Integer centresTotal = jdbc.queryForObject("SELECT COUNT(DISTINCT c.id)" + base, Integer.class, a);

        Map<String, List<LigneActivite>> parAxe = new LinkedHashMap<>();
        lignes.forEach((cle, v) -> parAxe.computeIfAbsent(cle.axe(), k -> new ArrayList<>())
                .add(new LigneActivite(cle.categorie(), centresLigne.getOrDefault(cle, 0), v[0], v[1], v[0] + v[1])));
        List<Groupe> groupes = parAxe.entrySet().stream().map(e -> new Groupe(e.getKey(),
                centresGroupe.getOrDefault(e.getKey(), 0),
                e.getValue().stream().mapToLong(LigneActivite::masculins).sum(),
                e.getValue().stream().mapToLong(LigneActivite::feminins).sum(),
                e.getValue().stream().mapToLong(LigneActivite::total).sum(), e.getValue())).toList();

        return new Synthese(periode.getId(), SaisieService.libelle(periode), cartes, lignesProvinces, groupes,
                centresTotal == null ? 0 : centresTotal, cartes.masculins(), cartes.feminins(), cartes.beneficiaires());
    }
}
