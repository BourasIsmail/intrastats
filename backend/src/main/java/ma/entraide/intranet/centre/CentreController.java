package ma.entraide.intranet.centre;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import ma.entraide.intranet.security.CurrentUsers;
import ma.entraide.intranet.statistique.EvolutionCentreService;
import ma.entraide.intranet.territoire.Province;
import ma.entraide.intranet.territoire.Region;
import ma.entraide.intranet.territoire.RegionRepository;
import ma.entraide.intranet.territoire.ScopeService;
import org.springframework.data.domain.Page;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api")
public class CentreController {

    public record CentreSummary(Long id, String code, String nomFr, String nomAr, Long provinceId,
                                String provinceNom, String regionNom, String type, int nbActivites,
                                int nbActivitesActives, boolean ferme) {}

    public record ActiviteDto(Long id, Long activiteId, String nom, String nomAr, Integer capacite, String responsable,
                              LocalDate dateOuverture, LocalDate dateCessation, String motifCessation,
                              Long responsableId, Integer superficie, String gestion, String gestionAutre,
                              String partenaire, LocalDate dateConvention) {}

    public record FoncierDto(String propriete, String situationFonciere, String proprietaire,
                             BigDecimal loyerMensuel, BigDecimal chargesLocatives, String numeroContrat,
                             LocalDate dateContrat, String avenant) {}

    public record EquipementDto(boolean eau, boolean electricite, boolean assainissement, boolean telephone,
                                boolean internet, int nbOrdinateurs, int nbImprimantes) {}

    public record CentreDetail(Long id, String code, String nomFr, String nomAr, String categorie, String type,
                               Long provinceId, Long communeId, String milieu, String adresse,
                               BigDecimal latitude, BigDecimal longitude, boolean positionExacte,
                               LocalDate dateConstruction, String telephone, String responsable,
                               LocalDate dateFermeture, String motifFermeture,
                               FoncierDto foncier, EquipementDto equipement, List<ActiviteDto> activites) {}

    public record CentreRequest(@NotBlank @Size(max = 30) String code,
                                @NotBlank @Size(max = 250) String nomFr,
                                @Size(max = 250) String nomAr,
                                String categorie, String type, Long provinceId, Long communeId, String milieu,
                                String adresse, BigDecimal latitude, BigDecimal longitude, Boolean positionExacte,
                                LocalDate dateConstruction, String telephone, String responsable,
                                @Valid FoncierDto foncier, @Valid EquipementDto equipement) {
        CentreService.CentreForm toForm() {
            return new CentreService.CentreForm(code, nomFr, nomAr, categorie, type, provinceId, communeId, milieu,
                    adresse, latitude, longitude, Boolean.TRUE.equals(positionExacte), dateConstruction, telephone,
                    responsable,
                    foncier == null ? null : new CentreService.FoncierForm(foncier.propriete(),
                            foncier.situationFonciere(), foncier.proprietaire(), foncier.loyerMensuel(),
                            foncier.chargesLocatives(), foncier.numeroContrat(), foncier.dateContrat(),
                            foncier.avenant()),
                    equipement == null ? null : new CentreService.EquipementForm(equipement.eau(),
                            equipement.electricite(), equipement.assainissement(), equipement.telephone(),
                            equipement.internet(), equipement.nbOrdinateurs(), equipement.nbImprimantes()));
        }
    }

    public record ActiviteRequest(Long activiteId, LocalDate dateOuverture, Integer capacite, Long responsableId,
                                  Integer superficie, @Size(max = 40) String gestion,
                                  @Size(max = 200) String gestionAutre, @Size(max = 200) String partenaire,
                                  LocalDate dateConvention) {
        CentreService.ActiviteForm toForm() {
            return new CentreService.ActiviteForm(activiteId, dateOuverture, capacite, responsableId, superficie,
                    gestion, gestionAutre, partenaire, dateConvention);
        }
    }

    public record FermetureRequest(LocalDate date, @NotBlank @Size(max = 255) String motif) {}

    public record CessationRequest(LocalDate date, @Size(max = 255) String motif) {}

    public record CatalogueItem(Long id, String nom, String nomAr, String abreviation) {}

    public record PageDto<T>(List<T> content, long total, int page, int size) {}

    private final CentreService service;
    private final ScopeService scope;
    private final CurrentUsers current;
    private final RegionRepository regions;
    private final EvolutionCentreService evolutionService;

    public CentreController(CentreService service, ScopeService scope, CurrentUsers current, RegionRepository regions,
                            EvolutionCentreService evolutionService) {
        this.evolutionService = evolutionService;
        this.service = service;
        this.scope = scope;
        this.current = current;
        this.regions = regions;
    }

    @GetMapping("/centres")
    @PreAuthorize("hasAuthority('CENTRE_LIRE')")
    public PageDto<CentreSummary> list(@RequestParam(required = false) Long provinceId,
                                       @RequestParam(required = false) String q,
                                       @RequestParam(defaultValue = "0") int page,
                                       @RequestParam(defaultValue = "20") int size) {
        var user = current.get();
        Page<Centre> result = service.search(user, provinceId, q, page, size);
        Map<Long, int[]> counts = service.activityStats(result.getContent());
        List<Province> provinces = scope.visibleProvinces(user);
        Map<Long, String> provinceNames = provinces.stream().collect(Collectors.toMap(Province::getId, Province::getNomFr));
        Map<Long, String> regionNames = regions.findAll().stream().collect(Collectors.toMap(Region::getId, Region::getNomFr));
        Map<Long, String> regionOfProvince = provinces.stream()
                .collect(Collectors.toMap(Province::getId, p -> regionNames.getOrDefault(p.getRegionId(), "")));
        List<CentreSummary> content = result.getContent().stream()
                .map(c -> new CentreSummary(c.getId(), c.getCode(), c.getNomFr(), c.getNomAr(), c.getProvinceId(),
                        provinceNames.get(c.getProvinceId()), regionOfProvince.get(c.getProvinceId()), c.getType(),
                        counts.getOrDefault(c.getId(), new int[]{0, 0})[0],
                        counts.getOrDefault(c.getId(), new int[]{0, 0})[1], c.isFerme()))
                .toList();
        return new PageDto<>(content, result.getTotalElements(), result.getNumber(), result.getSize());
    }

    @GetMapping("/centres/{id}")
    @PreAuthorize("hasAuthority('CENTRE_LIRE')")
    public CentreDetail get(@PathVariable Long id) {
        return detail(service.get(current.get(), id));
    }

    /** Courbes d'évolution du nombre de bénéficiaires du centre, une série par activité. */
    @GetMapping("/centres/{id}/evolution")
    @PreAuthorize("hasAuthority('CENTRE_LIRE') and hasAuthority('STATISTIQUE_LIRE')")
    public EvolutionCentreService.Evolution evolution(@PathVariable Long id) {
        return evolutionService.evolution(current.get(), id);
    }

    @PostMapping("/centres")
    @PreAuthorize("hasAuthority('CENTRE_GERER')")
    public CentreDetail create(@Valid @RequestBody CentreRequest r) {
        return detail(service.create(current.get(), r.toForm()));
    }

    @PutMapping("/centres/{id}")
    @PreAuthorize("hasAuthority('CENTRE_GERER')")
    public CentreDetail update(@PathVariable Long id, @Valid @RequestBody CentreRequest r) {
        return detail(service.update(current.get(), id, r.toForm()));
    }

    @PostMapping("/centres/{id}/activites")
    @PreAuthorize("hasAuthority('CENTRE_GERER')")
    public CentreDetail openActivity(@PathVariable Long id, @RequestBody ActiviteRequest r) {
        service.openActivity(current.get(), id, r.toForm());
        return detail(service.get(current.get(), id));
    }

    @PutMapping("/centres/{id}/activites/{centreActiviteId}")
    @PreAuthorize("hasAuthority('CENTRE_GERER')")
    public CentreDetail updateActivity(@PathVariable Long id, @PathVariable Long centreActiviteId,
                                       @Valid @RequestBody ActiviteRequest r) {
        service.updateActivity(current.get(), id, centreActiviteId, r.toForm());
        return detail(service.get(current.get(), id));
    }

    @PostMapping("/centres/{id}/activites/{centreActiviteId}/cesser")
    @PreAuthorize("hasAuthority('CENTRE_GERER')")
    public CentreDetail closeActivity(@PathVariable Long id, @PathVariable Long centreActiviteId,
                                      @Valid @RequestBody CessationRequest r) {
        service.closeActivity(current.get(), id, centreActiviteId, r.date(), r.motif());
        return detail(service.get(current.get(), id));
    }

    /** Fermeture d'un centre : admin ou provincial de sa province. Cesse aussi ses activités ouvertes. */
    @PostMapping("/centres/{id}/fermer")
    @PreAuthorize("hasAuthority('CENTRE_GERER')")
    public CentreDetail close(@PathVariable Long id, @Valid @RequestBody FermetureRequest r) {
        return detail(service.close(current.get(), id, r.date(), r.motif()));
    }

    /** Réouverture : réservée à l'administrateur. */
    @PostMapping("/centres/{id}/rouvrir")
    @PreAuthorize("hasAuthority('CENTRE_ROUVRIR')")
    public CentreDetail reopen(@PathVariable Long id) {
        return detail(service.reopen(current.get(), id));
    }

    @PostMapping("/centres/{id}/activites/{centreActiviteId}/rouvrir")
    @PreAuthorize("hasAuthority('CENTRE_ROUVRIR')")
    public CentreDetail reopenActivity(@PathVariable Long id, @PathVariable Long centreActiviteId) {
        service.reopenActivity(current.get(), id, centreActiviteId);
        return detail(service.get(current.get(), id));
    }

    @GetMapping("/centres/{id}/responsables")
    @PreAuthorize("hasAuthority('CENTRE_GERER')")
    public List<CentreService.ResponsableOption> responsables(@PathVariable Long id) {
        return service.responsablesPossibles(current.get(), id);
    }

    @GetMapping("/activites")
    @PreAuthorize("hasAuthority('CENTRE_LIRE')")
    public List<CatalogueItem> catalog() {
        return service.catalog().stream().filter(Activite::isActif).map(a -> new CatalogueItem(a.getId(), a.getNom(), a.getNomAr(), a.getAbreviation())).toList();
    }

    private CentreDetail detail(Centre c) {
        Map<Long, Activite> catalog = service.activityCatalog();
        List<CentreActivite> liees = service.activitiesOf(c.getId());
        Map<Long, String> responsables = service.responsableNames(liees);
        List<ActiviteDto> activites = liees.stream()
                .map(a -> new ActiviteDto(a.getId(), a.getActiviteId(),
                        catalog.containsKey(a.getActiviteId()) ? catalog.get(a.getActiviteId()).getNom() : "?",
                        catalog.containsKey(a.getActiviteId()) ? catalog.get(a.getActiviteId()).getNomAr() : null,
                        a.getCapacite(),
                        a.getResponsableId() != null ? responsables.get(a.getResponsableId()) : a.getResponsable(),
                        a.getDateOuverture(), a.getDateCessation(), a.getMotifCessation(),
                        a.getResponsableId(), a.getSuperficie(), a.getGestion(), a.getGestionAutre(),
                        a.getPartenaire(), a.getDateConvention()))
                .toList();
        FoncierDto foncier = service.foncierOf(c.getId())
                .map(f -> new FoncierDto(f.getPropriete(), f.getSituationFonciere(), f.getProprietaire(),
                        f.getLoyerMensuel(), f.getChargesLocatives(), f.getNumeroContrat(), f.getDateContrat(),
                        f.getAvenant()))
                .orElse(null);
        EquipementDto equipement = service.equipementOf(c.getId())
                .map(e -> new EquipementDto(e.isEau(), e.isElectricite(), e.isAssainissement(), e.isTelephone(),
                        e.isInternet(), e.getNbOrdinateurs(), e.getNbImprimantes()))
                .orElse(null);
        return new CentreDetail(c.getId(), c.getCode(), c.getNomFr(), c.getNomAr(), c.getCategorie(), c.getType(),
                c.getProvinceId(), c.getCommuneId(), c.getMilieu(), c.getAdresse(), c.getLatitude(), c.getLongitude(),
                c.isPositionExacte(), c.getDateConstruction(), c.getTelephone(), c.getResponsable(),
                c.getDateFermeture(), c.getMotifFermeture(),
                foncier, equipement, activites);
    }
}
