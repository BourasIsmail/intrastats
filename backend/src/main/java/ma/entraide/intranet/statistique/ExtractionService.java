package ma.entraide.intranet.statistique;

import ma.entraide.intranet.common.BusinessException;
import ma.entraide.intranet.periode.Periode;
import ma.entraide.intranet.periode.PeriodeRepository;
import ma.entraide.intranet.security.CurrentUser;
import ma.entraide.intranet.territoire.Province;
import ma.entraide.intranet.territoire.ScopeService;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Extraction des statistiques sur une plage de périodes (de ... à ...), au format Excel ou PDF :
 * <ul>
 *   <li>DETAIL : une ligne par centre, activité et mois, avec la période et le statut de la saisie ;</li>
 *   <li>CUMUL : une ligne par centre et activité, les valeurs mensuelles étant additionnées sur la plage
 *       (avec le nombre de mois saisis, pour calculer une moyenne si besoin).</li>
 * </ul>
 * Le périmètre de l'utilisateur est toujours appliqué. Seules les lignes effectivement saisies sont extraites.
 */
@Service
public class ExtractionService {

    public static final int MAX_LIGNES_EXCEL = 800_000;
    public static final int MAX_LIGNES_PDF = 15_000;

    public enum Mode { DETAIL, CUMUL }

    public record Critere(Periode debut, Periode fin, Mode mode, List<Long> provinceIds) {
        public String libellePlage() {
            return SaisieService.libelle(debut) + (debut.getId().equals(fin.getId()) ? "" : " – " + SaisieService.libelle(fin));
        }
    }

    /** Une ligne extraite. En CUMUL, annee / mois sont null et nbMois vaut le nombre de mois saisis. */
    public record Ligne(long provinceId, String province, long centreId, String centre, String centreAr, String activite,
                        Integer annee, Integer mois, long nbMois, Long masculins, Long feminins, Long titulaires,
                        Long vacataires, Long volontaires, Long associations, Long autreDep, String etat, String motif,
                        String statut) {
        public Long total() {
            return masculins == null && feminins == null ? null : (masculins == null ? 0 : masculins) + (feminins == null ? 0 : feminins);
        }
    }

    private static final String DE = """
            FROM statistique s
            JOIN periode per ON per.id = s.periode_id
            JOIN centre_activite ca ON ca.id = s.centre_activite_id
            JOIN centre c ON c.id = ca.centre_id
            JOIN activite a ON a.id = ca.activite_id
            JOIN province pr ON pr.id = c.province_id
            LEFT JOIN saisie_province sp ON sp.province_id = pr.id AND sp.periode_id = per.id
            """;

    private final PeriodeRepository periodes;
    private final ScopeService scope;
    private final JdbcTemplate jdbc;

    public ExtractionService(PeriodeRepository periodes, ScopeService scope, DataSource dataSource) {
        this.periodes = periodes;
        this.scope = scope;
        // Résultats lus au fil de l'eau (pas de chargement complet en mémoire) : l'extraction peut dépasser 600 000 lignes.
        // (Propre à MySQL : H2, utilisé par les tests, n'accepte pas cette valeur.)
        JdbcTemplate t = new JdbcTemplate(dataSource);
        try (java.sql.Connection cx = dataSource.getConnection()) {
            if (cx.getMetaData().getDatabaseProductName().toLowerCase().contains("mysql")) {
                t.setFetchSize(Integer.MIN_VALUE);
            }
        } catch (java.sql.SQLException e) {
            throw new IllegalStateException("Base de données inaccessible", e);
        }
        this.jdbc = t;
    }

    public Critere critere(CurrentUser user, Long debutId, Long finId, String mode, Long regionId, Long provinceId) {
        Periode debut = periodes.findById(debutId).orElseThrow(() -> BusinessException.notFound("Période de début introuvable"));
        Periode fin = periodes.findById(finId).orElseThrow(() -> BusinessException.notFound("Période de fin introuvable"));
        if (cle(debut) > cle(fin)) {
            throw BusinessException.invalid("Plage de périodes invalide", List.of("la période de début doit précéder la période de fin"));
        }
        Mode m;
        try {
            m = mode == null || mode.isBlank() ? Mode.DETAIL : Mode.valueOf(mode.toUpperCase());
        } catch (IllegalArgumentException e) {
            throw BusinessException.invalid("Mode inconnu", List.of("mode : DETAIL ou CUMUL"));
        }
        List<Long> provinces = scope.visibleProvinces(user).stream()
                .filter(p -> regionId == null || regionId.equals(p.getRegionId()))
                .filter(p -> provinceId == null || provinceId.equals(p.getId()))
                .map(Province::getId)
                .toList();
        if (provinces.isEmpty()) {
            throw BusinessException.forbidden("Aucune province de votre périmètre ne correspond à ce filtre");
        }
        return new Critere(debut, fin, m, provinces);
    }

    private static int cle(Periode p) {
        return p.getAnnee() * 12 + p.getMois();
    }

    private static String in(int n) {
        return "(" + "?,".repeat(n - 1) + "?)";
    }

    private Object[] args(Critere c) {
        List<Object> a = new ArrayList<>();
        a.add(cle(c.debut()));
        a.add(cle(c.fin()));
        a.addAll(c.provinceIds());
        return a.toArray();
    }

    private static String where(Critere c) {
        return " WHERE (per.annee * 12 + per.mois) BETWEEN ? AND ? AND pr.id IN " + in(c.provinceIds().size()) + " ";
    }

    @Transactional(readOnly = true)
    public long compter(Critere c) {
        String sql = c.mode() == Mode.DETAIL
                ? "SELECT COUNT(*) " + DE + where(c)
                : "SELECT COUNT(DISTINCT s.centre_activite_id) " + DE + where(c);
        Long n = new JdbcTemplate(jdbc.getDataSource()).queryForObject(sql, Long.class, args(c));
        return n == null ? 0 : n;
    }

    /** Lit les lignes une à une (ordre : province, centre, activité, période). */
    @Transactional(readOnly = true)
    public void lire(Critere c, Consumer<Ligne> sortie) {
        String sql;
        if (c.mode() == Mode.DETAIL) {
            sql = "SELECT pr.id AS pid, pr.nom_fr AS province, c.id AS cid, c.nom_fr AS centre, c.nom_ar AS centre_ar, a.nom AS activite,"
                    + " per.annee, per.mois, 1 AS nb, s.masculins, s.feminins, s.agents_titulaires, s.agents_vacataires,"
                    + " s.agents_volontaires, s.agents_associations, s.agents_autre_dep, s.etat_centre, s.motif,"
                    + " COALESCE(sp.statut, 'NON_COMMENCEE') AS statut " + DE + where(c)
                    + " ORDER BY pr.nom_fr, c.nom_fr, a.nom, per.annee, per.mois";
        } else {
            sql = "SELECT pr.id AS pid, pr.nom_fr AS province, c.id AS cid, c.nom_fr AS centre, c.nom_ar AS centre_ar, a.nom AS activite,"
                    + " NULL AS annee, NULL AS mois, COUNT(*) AS nb, SUM(s.masculins) AS masculins, SUM(s.feminins) AS feminins,"
                    + " SUM(s.agents_titulaires) AS agents_titulaires, SUM(s.agents_vacataires) AS agents_vacataires,"
                    + " SUM(s.agents_volontaires) AS agents_volontaires, SUM(s.agents_associations) AS agents_associations,"
                    + " SUM(s.agents_autre_dep) AS agents_autre_dep, NULL AS etat_centre, NULL AS motif, NULL AS statut " + DE + where(c)
                    + " GROUP BY ca.id, pr.id, pr.nom_fr, c.id, c.nom_fr, c.nom_ar, a.nom ORDER BY pr.nom_fr, c.nom_fr, a.nom";
        }
        jdbc.query(sql, rs -> {
            sortie.accept(new Ligne(rs.getLong("pid"), rs.getString("province"), rs.getLong("cid"), rs.getString("centre"),
                    rs.getString("centre_ar"), rs.getString("activite"),
                    (Integer) rs.getObject("annee"), (Integer) rs.getObject("mois"), rs.getLong("nb"),
                    nb(rs, "masculins"), nb(rs, "feminins"), nb(rs, "agents_titulaires"), nb(rs, "agents_vacataires"),
                    nb(rs, "agents_volontaires"), nb(rs, "agents_associations"), nb(rs, "agents_autre_dep"),
                    rs.getString("etat_centre"), rs.getString("motif"), rs.getString("statut")));
        }, args(c));
    }

    private static Long nb(java.sql.ResultSet rs, String col) throws java.sql.SQLException {
        Object o = rs.getObject(col);
        return o == null ? null : ((Number) o).longValue();
    }

    // ------------------------------------------------------------------ Excel

    @Transactional(readOnly = true)
    public byte[] xlsx(Critere c) {
        long n = compter(c);
        if (n > MAX_LIGNES_EXCEL) {
            throw BusinessException.invalid("Extraction trop volumineuse (" + n + " lignes)",
                    List.of("choisissez une plage plus courte, une région ou une province, ou le mode cumul"));
        }
        boolean detail = c.mode() == Mode.DETAIL;
        String[] titres = detail
                ? new String[]{"Province", "Centre", "Activité", "Année", "Mois", "Masculins", "Féminins", "Total bénéficiaires",
                        "Agents titulaires", "Agents vacataires", "Agents volontaires", "Agents des associations",
                        "Agents autre département", "État du centre", "Motif / observation", "Statut de la saisie"}
                : new String[]{"Province", "Centre", "Activité", "Mois saisis", "Masculins", "Féminins", "Total bénéficiaires",
                        "Agents titulaires", "Agents vacataires", "Agents volontaires", "Agents des associations",
                        "Agents autre département"};
        try (SXSSFWorkbook wb = new SXSSFWorkbook(200); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = wb.createSheet("Statistiques");
            Font bold = wb.createFont();
            bold.setBold(true);
            CellStyle head = wb.createCellStyle();
            head.setFont(bold);
            Row header = sheet.createRow(0);
            for (int i = 0; i < titres.length; i++) {
                Cell cell = header.createCell(i);
                cell.setCellValue(titres[i]);
                cell.setCellStyle(head);
                sheet.setColumnWidth(i, (i < 3 ? 34 : (i == titres.length - 2 && detail ? 28 : 16)) * 256);
            }
            sheet.createFreezePane(0, 1);
            int[] r = {1};
            lire(c, l -> {
                Row row = sheet.createRow(r[0]++);
                int k = 0;
                row.createCell(k++).setCellValue(l.province());
                row.createCell(k++).setCellValue(l.centre());
                row.createCell(k++).setCellValue(l.activite());
                if (detail) {
                    row.createCell(k++).setCellValue(l.annee());
                    row.createCell(k++).setCellValue(l.mois());
                } else {
                    row.createCell(k++).setCellValue(l.nbMois());
                }
                for (Long v : new Long[]{l.masculins(), l.feminins(), l.total(), l.titulaires(), l.vacataires(),
                        l.volontaires(), l.associations(), l.autreDep()}) {
                    if (v != null) {
                        row.createCell(k).setCellValue(v);
                    }
                    k++;
                }
                if (detail) {
                    row.createCell(k++).setCellValue(EtatCentre.valueOf(l.etat()).libelle());
                    row.createCell(k++).setCellValue(l.motif() == null ? "" : l.motif());
                    row.createCell(k).setCellValue(l.statut());
                }
            });
            wb.write(out);
            wb.dispose();
            return out.toByteArray();
        } catch (IOException e) {
            throw new BusinessException(HttpStatus.INTERNAL_SERVER_ERROR, "Extraction impossible");
        }
    }
}
