import java.nio.file.*;
import java.util.*;
import org.semanticweb.owlapi.apibinding.OWLManager;
import org.semanticweb.owlapi.model.*;
import org.semanticweb.HermiT.Reasoner;

/** Run from the repository root using OWLAPI 5.5.1 and HermiT 1.4.5.519. */
public class DomainReleaseCheck {
  static void check(boolean value, String message) {
    if (!value) throw new AssertionError(message);
  }
  public static void main(String[] args) throws Exception {
    var release = Path.of("releases/0.2.3/odo.owl");
    check(!Files.exists(Path.of("releases/latest/odo.owl")), "mutable latest alias must remain retired");
    if (args.length > 0) check(Arrays.equals(Files.readAllBytes(release),
        Files.readAllBytes(Path.of(args[0]))), "consumer differs");
    var manager = OWLManager.createOWLOntologyManager();
    var baseline = manager.loadOntologyFromOntologyDocument(Path.of("releases/0.1.0/odo.owl").toFile());
    var ontology = manager.loadOntologyFromOntologyDocument(release.toFile());
    var f = manager.getOWLDataFactory();
    String ns = "http://integratedmodelling.org/odo#";
    check(!ontology.containsObjectPropertyInSignature(IRI.create(ns + "inherits")),
        "retired predicate inheritance property");
    check(ontology.containsObjectPropertyInSignature(IRI.create(ns + "impliesPredicate")),
        "predicate implication property");
    for (var name : List.of("changedFrom", "changedTo")) {
      var property = f.getOWLObjectProperty(IRI.create(ns + name));
      check(ontology.containsObjectPropertyInSignature(property.getIRI()), "missing " + name);
      check(ontology.containsAxiom(f.getOWLObjectPropertyDomainAxiom(property,
          f.getOWLClass(IRI.create(ns + "Event")))), name + " must describe an event endpoint");
    }

    check(ontology.getOntologyID().getVersionIRI().orElseThrow().toString()
        .equals("http://integratedmodelling.org/odo/0.2.3"), "version IRI");
    check(ontology.annotations().anyMatch(a -> a.getProperty().equals(f.getOWLVersionInfo())
        && a.getValue().asLiteral().map(v -> v.getLiteral().equals("Version 0.2.3")).orElse(false)),
        "version info");
    var oldReasoner = new Reasoner.ReasonerFactory().createReasoner(baseline);
    var reasoner = new Reasoner.ReasonerFactory().createReasoner(ontology);
    try {
      check(oldReasoner.isConsistent(), "baseline inconsistent");
      check(reasoner.isConsistent(), "release inconsistent");
      var energy = f.getOWLClass(IRI.create(ns + "Energy"));
      var extensive = f.getOWLClass(IRI.create(ns + "ExtensivePhysicalProperty"));
      var intensive = f.getOWLClass(IRI.create(ns + "IntensivePhysicalProperty"));
      check(ontology.containsAxiom(f.getOWLSubClassOfAxiom(energy, extensive)), "Energy must be extensive");
      check(!reasoner.isEntailed(f.getOWLSubClassOfAxiom(energy, intensive)), "Energy remains intensive");
      check(reasoner.isSatisfiable(energy), "Energy unsatisfiable");
      check(ontology.annotationAssertionAxioms(energy.getIRI()).anyMatch(a ->
          a.getProperty().getIRI().toString().equals(ns + "unit")
              && a.getValue().asLiteral().map(v -> v.getLiteral().equals("J")).orElse(false)),
          "Energy lost joule default unit");
      System.out.println("PASS: Energy extensive, satisfiable, not intensive, joule unit retained.");
      var frequency = f.getOWLClass(IRI.create(ns + "Frequency"));
      var duration = f.getOWLClass(IRI.create(ns + "Duration"));
      check(reasoner.isSatisfiable(frequency), "Frequency unsatisfiable");
      check(reasoner.isEntailed(f.getOWLSubClassOfAxiom(frequency, intensive)), "Frequency must be intensive");
      check(!reasoner.isEntailed(f.getOWLSubClassOfAxiom(frequency, extensive)), "Frequency must not be extensive");
      check(!reasoner.isEntailed(f.getOWLSubClassOfAxiom(frequency, f.getOWLClass(IRI.create(ns + "Numerosity")))), "Frequency is not a count");
      for (var entry : Map.of(frequency, "Hz", duration, "s").entrySet())
        check(ontology.annotationAssertionAxioms(entry.getKey().getIRI()).anyMatch(a ->
            a.getProperty().getIRI().toString().equals(ns + "unit") &&
            a.getValue().asLiteral().map(v -> v.getLiteral().equals(entry.getValue())).orElse(false)), "cycle quantity unit");
      System.out.println("PASS: Frequency intensive, satisfiable; Frequency Hz and Duration seconds.");
      var collectiveSubject = f.getOWLClass(IRI.create(ns + "CollectiveSubject"));
      var collectiveAgent = f.getOWLClass(IRI.create(ns + "CollectiveAgent"));
      var subject = f.getOWLClass(IRI.create(ns + "Subject"));
      var agent = f.getOWLClass(IRI.create(ns + "Agent"));
      for (var entry : Map.of(collectiveSubject, subject, collectiveAgent, agent).entrySet()) {
        var collective = entry.getKey();
        check(ontology.getSubClassAxiomsForSubClass(collective).size() == 1
            && ontology.containsAxiom(f.getOWLSubClassOfAxiom(collective, entry.getValue())),
            "collective must have only its matching kind parent");
        check(reasoner.isSatisfiable(collective), "collective unsatisfiable");
        check(ontology.getEquivalentClassesAxioms(collective).isEmpty(), "collective equivalence");
        check(ontology.annotationAssertionAxioms(collective.getIRI()).anyMatch(a ->
            a.getProperty().getIRI().toString().equals(ns + "isAbstract")
                && a.getValue().asLiteral().map(v -> v.getLiteral().equals("true")).orElse(false)),
            "collective must be abstract");
        check(ontology.annotationAssertionAxioms(collective.getIRI()).noneMatch(a ->
            a.getProperty().getIRI().toString().equals(ns + "isCollective")),
            "entity kind must not activate observational collection annotation");
        check(reasoner.isSatisfiable(f.getOWLObjectIntersectionOf(entry.getValue(),
            f.getOWLObjectComplementOf(collective))), "collective exhausts base kind");
        check(reasoner.isSatisfiable(f.getOWLObjectIntersectionOf(collective,
            f.getOWLObjectMaxCardinality(0,
                f.getOWLObjectProperty(IRI.create(ns + "observationallyContains")), f.getOWLThing()))),
            "collective implies observational containment");
      }
      check(!reasoner.isSatisfiable(f.getOWLObjectIntersectionOf(collectiveSubject, collectiveAgent)),
          "collective Subject/Agent kinds overlap");
      var collectiveFixture = manager.createOntology(IRI.create("urn:odo-test:collectives"));
      manager.addAxioms(collectiveFixture, ontology.getAxioms());
      var member = f.getOWLObjectProperty(IRI.create("urn:odo-test:member"));
      var structuralGroup = f.getOWLClass(IRI.create("urn:odo-test:structuralGroup"));
      var actingGroup = f.getOWLClass(IRI.create("urn:odo-test:actingGroup"));
      manager.addAxioms(collectiveFixture, Set.of(
          f.getOWLSubClassOfAxiom(structuralGroup, collectiveSubject),
          f.getOWLSubClassOfAxiom(structuralGroup, f.getOWLObjectSomeValuesFrom(member, agent)),
          f.getOWLSubClassOfAxiom(actingGroup, collectiveAgent),
          f.getOWLSubClassOfAxiom(actingGroup, f.getOWLObjectSomeValuesFrom(member, subject)),
          f.getOWLSubClassOfAxiom(actingGroup, f.getOWLObjectAllValuesFrom(member, subject))));
      var collectiveReasoner = new Reasoner.ReasonerFactory().createReasoner(collectiveFixture);
      try {
        check(collectiveReasoner.isSatisfiable(structuralGroup), "Agent members retype Subject group");
        check(collectiveReasoner.isSatisfiable(actingGroup), "collective agency requires Agent members");
      } finally { collectiveReasoner.dispose(); }
      System.out.println("PASS: abstract distinct collective roots, nonexhaustiveness, no collection annotation or containment, independent member/group agency.");
      var derivative = f.getOWLClass(IRI.create(ns + "ChangeRate"));
      var numeric = f.getOWLClass(IRI.create(ns + "ContinuousNumericallyQuantifiableQuality"));
      var describesNumeric = f.getOWLObjectSomeValuesFrom(
          f.getOWLObjectProperty(IRI.create(ns + "describesQuality")), numeric);
      check(ontology.containsAxiom(f.getOWLSubClassOfAxiom(derivative, numeric)), "derivative numeric parent");
      check(ontology.containsAxiom(f.getOWLSubClassOfAxiom(derivative, describesNumeric)), "derivative operand link");
      check(ontology.annotationAssertionAxioms(derivative.getIRI()).anyMatch(a ->
          a.getProperty().getIRI().toString().equals(ns + "isAbstract")
              && a.getValue().asLiteral().map(v -> v.getLiteral().equals("true")).orElse(false)),
          "derivative must be abstract");
      check(reasoner.isSatisfiable(derivative), "derivative unsatisfiable");
      for (String kind : List.of("IntensivePhysicalProperty", "ExtensivePhysicalProperty"))
        check(!reasoner.isEntailed(f.getOWLSubClassOfAxiom(derivative,
            f.getOWLClass(IRI.create(ns + kind)))), "derivative imposes universal spatial kind " + kind);
      check(!reasoner.isSatisfiable(f.getOWLObjectIntersectionOf(derivative,
          f.getOWLClass(IRI.create(ns + "Process")))), "derivative confused with process");
      System.out.println("PASS: abstract numeric ChangeRate, operand link, satisfiability and dimension-neutral foundation.");
      var domain = f.getOWLClass(IRI.create(ns + "Domain"));
      var epistemic = f.getOWLClass(IRI.create(ns + "Epistemic"));
      var kinds = List.of("PhysicalDomain", "KnowledgeDomain", "NormativeDomain").stream()
          .map(n -> f.getOWLClass(IRI.create(ns + n))).toList();
      check(ontology.containsAxiom(f.getOWLSubClassOfAxiom(domain, epistemic)), "Domain parent changed");
      for (var kind : kinds) {
        check(ontology.containsAxiom(f.getOWLSubClassOfAxiom(kind, domain)), "missing Domain parent");
        check(reasoner.isSatisfiable(kind), "unsatisfiable " + kind);
      }
      for (int i=0; i<kinds.size(); i++) for (int j=i+1; j<kinds.size(); j++)
        check(!reasoner.isSatisfiable(f.getOWLObjectIntersectionOf(kinds.get(i), kinds.get(j))),
            "domain branches overlap");
      check(reasoner.isSatisfiable(f.getOWLObjectIntersectionOf(domain,
          f.getOWLObjectComplementOf(f.getOWLObjectUnionOf(new HashSet<>(kinds))))), "exhaustive branches");
      check(reasoner.isSatisfiable(f.getOWLObjectIntersectionOf(epistemic,
          f.getOWLObjectComplementOf(kinds.get(1)))), "Epistemic equated with KnowledgeDomain");
      var interprets = f.getOWLObjectProperty(IRI.create(ns + "interpretsPhysicalDomain"));
      var physical = kinds.get(0);
      var knowledge = kinds.get(1);
      check(ontology.containsAxiom(f.getOWLObjectPropertyDomainAxiom(interprets, knowledge)), "interpretation source");
      check(ontology.containsAxiom(f.getOWLObjectPropertyRangeAxiom(interprets, physical)), "interpretation target");
      check(ontology.containsAxiom(f.getOWLSubClassOfAxiom(knowledge,
          f.getOWLObjectSomeValuesFrom(interprets, physical))), "missing interpretation existential");
      check(!reasoner.isSatisfiable(f.getOWLObjectIntersectionOf(knowledge,
          f.getOWLObjectMaxCardinality(0, interprets, physical))), "KnowledgeDomain permits no interpretation");
      check(reasoner.isSatisfiable(f.getOWLObjectIntersectionOf(knowledge,
          f.getOWLObjectMinCardinality(2, interprets, physical))), "multiple physical targets disallowed");
      check(reasoner.isSatisfiable(f.getOWLObjectIntersectionOf(physical,
          f.getOWLObjectMinCardinality(2, interprets.getInverseProperty(), knowledge))), "multiple interpreters disallowed");
      var configuration = f.getOWLClass(IRI.create(ns + "Configuration"));
      var quality = f.getOWLClass(IRI.create(ns + "Quality"));
      var describesConfiguration = f.getOWLObjectProperty(IRI.create(ns + "describesConfiguration"));
      var describesQuality = f.getOWLObjectProperty(IRI.create(ns + "describesQuality"));
      check(ontology.containsAxiom(f.getOWLObjectPropertyDomainAxiom(describesConfiguration, domain)),
          "configuration description source");
      check(ontology.containsAxiom(f.getOWLObjectPropertyRangeAxiom(describesConfiguration, configuration)),
          "configuration description target");
      check(!reasoner.isEntailed(f.getOWLSubObjectPropertyOfAxiom(describesConfiguration, describesQuality)),
          "configuration descriptions inherit quality range");
      check(ontology.getAxioms(AxiomType.OBJECT_PROPERTY_RANGE).stream().filter(a -> a.getProperty().equals(describesQuality))
          .allMatch(a -> a.getRange().equals(quality)), "quality description range changed");
      var descriptionFixture = manager.createOntology(IRI.create("urn:odo-test:configuration-description"));
      manager.addAxioms(descriptionFixture, ontology.getAxioms());
      var earth = f.getOWLClass(IRI.create("urn:odo-test:EarthSystem"));
      var mars = f.getOWLClass(IRI.create("urn:odo-test:MarsSystem"));
      var parent = f.getOWLClass(IRI.create("urn:odo-test:EarthDomain"));
      var child = f.getOWLClass(IRI.create("urn:odo-test:MultiDomain"));
      manager.addAxioms(descriptionFixture, Set.of(
          f.getOWLSubClassOfAxiom(earth, configuration), f.getOWLSubClassOfAxiom(mars, configuration),
          f.getOWLDisjointClassesAxiom(earth, mars), f.getOWLSubClassOfAxiom(parent, physical),
          f.getOWLSubClassOfAxiom(parent, f.getOWLObjectSomeValuesFrom(describesConfiguration, earth)),
          f.getOWLSubClassOfAxiom(child, parent),
          f.getOWLSubClassOfAxiom(child, f.getOWLObjectSomeValuesFrom(describesConfiguration, mars))));
      var descriptionReasoner = new Reasoner.ReasonerFactory().createReasoner(descriptionFixture);
      try {
        check(descriptionReasoner.isSatisfiable(child), "independent configuration witnesses conflated");
        check(!descriptionReasoner.isEntailed(f.getOWLSubClassOfAxiom(parent, quality)), "Domain inferred Quality");
        check(!descriptionReasoner.isEntailed(f.getOWLSubClassOfAxiom(earth, quality)), "Configuration inferred Quality");
        check(!descriptionReasoner.isSatisfiable(f.getOWLObjectIntersectionOf(child,
            f.getOWLObjectMaxCardinality(1, describesConfiguration, configuration))), "maximum-one conflict missed");
        check(!descriptionReasoner.isSatisfiable(f.getOWLObjectIntersectionOf(parent,
            f.getOWLObjectAllValuesFrom(describesConfiguration, mars))), "universal conflict missed");
        check(descriptionFixture.getAxioms(AxiomType.CLASS_ASSERTION).isEmpty(), "description fixture uses instances");
      } finally { descriptionReasoner.dispose(); }
      // Deliberately satisfiable: OWL can supply an anonymous witness. This is why
      // k.LAB must separately reject authored KnowledgeDomains with no explicit link.
      var witnessOntology = manager.createOntology(IRI.create("urn:odo-test:open-world"));
      manager.addAxioms(witnessOntology, ontology.getAxioms());
      manager.addAxiom(witnessOntology, f.getOWLClassAssertionAxiom(knowledge,
          f.getOWLNamedIndividual(IRI.create("urn:odo-test:unlinkedKnowledge"))));
      var witnessReasoner = new Reasoner.ReasonerFactory().createReasoner(witnessOntology);
      try { check(witnessReasoner.isConsistent(), "open-world witness unexpectedly rejected"); }
      finally { witnessReasoner.dispose(); }
      var inherent = f.getOWLObjectProperty(IRI.create(ns + "isInherentTo"));
      var emerges = f.getOWLObjectProperty(IRI.create(ns + "emergesFrom"));
      var process = f.getOWLClass(IRI.create(ns + "Process"));
      check(reasoner.isSatisfiable(f.getOWLObjectIntersectionOf(configuration,
          f.getOWLObjectSomeValuesFrom(emerges, process))), "Process emergence ingredient excluded");
      check(reasoner.isSatisfiable(f.getOWLObjectIntersectionOf(configuration,
          f.getOWLObjectMaxCardinality(0,inherent,f.getOWLThing()))), "Configuration still requires native inherency");
      var contains = f.getOWLObjectProperty(IRI.create(ns + "observationallyContains"));
      check(ontology.containsObjectPropertyInSignature(contains.getIRI()), "observational containment property missing");
      check(ontology.getTransitiveObjectPropertyAxioms(contains).isEmpty(), "containment accidentally transitive");
      check(ontology.getInverseObjectPropertyAxioms(contains).isEmpty(), "containment has an unintended inverse");
      check(ontology.getObjectSubPropertyAxiomsForSubProperty(contains).isEmpty(), "containment has unintended property ancestry");
      check(ontology.containsAnnotationPropertyInSignature(IRI.create("urn:klab:validation:observational-containment")),
          "asserted containment marker vocabulary missing");
      System.out.println("PASS: observational containment vocabulary, no inverse/transitivity/ancestry, independent Configuration and process emergence.");
      var before = oldReasoner.getUnsatisfiableClasses().getEntitiesMinusBottom();
      var after = reasoner.getUnsatisfiableClasses().getEntitiesMinusBottom();
      check(before.equals(after), "named-class satisfiability regression: " + after);
      System.out.println("PASS: versions, byte parity, consistency, disjointness, nonexhaustiveness, Epistemic distinction, interpretation typing/existential/many-to-many, open-world validation boundary.");
      System.out.println("Baseline unsatisfiable named classes (unchanged): " + before);
      System.out.println("PASS: describesConfiguration typing, quality-range isolation, independent inherited witnesses, universal/cardinality conflicts, class-level translation.");
    } finally { oldReasoner.dispose(); reasoner.dispose(); }
  }
}
