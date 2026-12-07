package ma.entraide.intranet.statistique;

import ma.entraide.intranet.centre.Centre;
import ma.entraide.intranet.centre.CentreService;
import ma.entraide.intranet.security.CurrentUser;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Évolution mensuelle du nombre de bénéficiaires d'un centre, activité par activité. Le périmètre de l'utilisateur est contrôlé
 * (un centre hors périmètre est refusé comme partout ailleurs). Seules les périodes comptées dans les statistiques sont
 * reprises, et seulement les mois où des chiffres ont été saisis : un mois sans saisie n'est pas un mois à zéro.
 */
@Service
public class EvolutionCentreService {

    public record Point(int annee, int mois, long masculins, long feminins) {}

    public record Serie(Long activiteId, String activite, List<Point> points) {}

    public record Evolution(Long centreId, String centre, List<Serie> series) {}

    private final JdbcTemplate jdbc;
    private final CentreService centres;

    public EvolutionCentreService(JdbcTemplate jdbc, CentreService centres) {
        this.jdbc = jdbc;
        this.centres = centres;
    }

    @Transactional(readOnly = true)
    public Evolution evolution(CurrentUser user, Long centreId) {
        Centre centre = centres.get(user, centreId);   // 404 / 403 hors périmètre
        Map<Long, String> noms = new LinkedHashMap<>();
        Map<Long, List<Point>> points = new LinkedHashMap<>();
        jdbc.query("SELECT a.id, a.nom, per.annee, per.mois, COALESCE(SUM(s.masculins), 0), COALESCE(SUM(s.feminins), 0)"
                + " FROM statistique s"
                + " JOIN periode per ON per.id = s.periode_id"
                + " JOIN centre_activite ca ON ca.id = s.centre_activite_id"
                + " JOIN activite a ON a.id = ca.activite_id"
                + " WHERE ca.centre_id = ? AND per.comptee_en_stats = TRUE"
                + "   AND (s.masculins IS NOT NULL OR s.feminins IS NOT NULL)"
                + " GROUP BY a.id, a.nom, per.annee, per.mois"
                + " ORDER BY a.nom, a.id, per.annee, per.mois", rs -> {
            long id = rs.getLong(1);
            noms.putIfAbsent(id, rs.getString(2));
            points.computeIfAbsent(id, k -> new ArrayList<>())
                    .add(new Point(rs.getInt(3), rs.getInt(4), rs.getLong(5), rs.getLong(6)));
        }, centreId);
        List<Serie> series = new ArrayList<>();
        noms.forEach((id, nom) -> series.add(new Serie(id, nom, points.get(id))));
        return new Evolution(centre.getId(), centre.getNomFr(), series);
    }
}
