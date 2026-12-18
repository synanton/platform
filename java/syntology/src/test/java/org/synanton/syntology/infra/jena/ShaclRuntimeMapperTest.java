package org.synanton.syntology.infra.jena;

import org.apache.jena.rdf.model.Model;
import org.apache.jena.rdf.model.ModelFactory;
import org.apache.jena.rdf.model.Resource;
import org.apache.jena.shacl.ShaclValidator;
import org.apache.jena.shacl.Shapes;
import org.apache.jena.vocabulary.RDF;
import org.junit.jupiter.api.Test;
import org.synanton.syntology.domain.model.schema.ClassSchema;
import org.synanton.syntology.domain.model.schema.OntologyMeta;
import org.synanton.syntology.domain.model.schema.OntologySchemaIr;
import org.synanton.syntology.domain.model.schema.PropertySchema;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ShaclRuntimeMapperTest {

    private final ShaclRuntimeMapper mapper = new ShaclRuntimeMapper();

    @Test
    void shouldValidateInstanceAgainstCompiledShapes() {
        OntologySchemaIr ir = new OntologySchemaIr(
                new OntologyMeta("demo", "http://example.org/ont#", "ex", "Demo", null),
                List.of(new ClassSchema(
                        "Person",
                        "Person",
                        List.of(),
                        List.of(new PropertySchema("name", "ex:name", "xsd:string", 1, 1))
                )),
                List.of()
        );

        Model shapesModel = mapper.toModel(ir);
        Shapes shapes = Shapes.parse(shapesModel);

        Model valid = ModelFactory.createDefaultModel();
        Resource alice = valid.createResource("http://example.org/alice");
        alice.addProperty(RDF.type, valid.createResource("http://example.org/ont#Person"));
        alice.addProperty(valid.createProperty("http://example.org/ont#name"), "Alice");
        assertThat(ShaclValidator.get().validate(shapes, valid.getGraph()).conforms()).isTrue();

        Model invalid = ModelFactory.createDefaultModel();
        Resource bob = invalid.createResource("http://example.org/bob");
        bob.addProperty(RDF.type, invalid.createResource("http://example.org/ont#Person"));
        assertThat(ShaclValidator.get().validate(shapes, invalid.getGraph()).conforms()).isFalse();
    }

    @Test
    void shouldValidateAllowedValuesConstraint() {
        OntologySchemaIr ir = new OntologySchemaIr(
                new OntologyMeta("demo", "http://example.org/ont#", "ex", "Demo", null),
                List.of(new ClassSchema(
                        "Person",
                        "Person",
                        List.of(),
                        List.of(new PropertySchema("name", "ex:name", "xsd:string", null, null,
                                List.of("Alice", "Bob")))
                )),
                List.of()
        );
        Shapes shapes = Shapes.parse(mapper.toModel(ir));

        Model valid = ModelFactory.createDefaultModel();
        Resource alice = valid.createResource("http://example.org/alice");
        alice.addProperty(RDF.type, valid.createResource("http://example.org/ont#Person"));
        alice.addProperty(valid.createProperty("http://example.org/ont#name"), "Alice");
        assertThat(ShaclValidator.get().validate(shapes, valid.getGraph()).conforms()).isTrue();

        Model invalid = ModelFactory.createDefaultModel();
        Resource carol = invalid.createResource("http://example.org/carol");
        carol.addProperty(RDF.type, invalid.createResource("http://example.org/ont#Person"));
        carol.addProperty(invalid.createProperty("http://example.org/ont#name"), "Carol");
        assertThat(ShaclValidator.get().validate(shapes, invalid.getGraph()).conforms()).isFalse();
    }

    @Test
    void emptyAllowedValuesAreOmittedFromSchemaIrJsonForBackwardCompatibleDigests() throws Exception {
        var objectMapper = new com.fasterxml.jackson.databind.ObjectMapper();
        String withoutValues = objectMapper.writeValueAsString(
                new PropertySchema("name", "ex:name", "xsd:string", 1, 1));
        String withValues = objectMapper.writeValueAsString(
                new PropertySchema("name", "ex:name", "xsd:string", 1, 1, List.of("Alice")));

        assertThat(withoutValues).doesNotContain("allowedValues");
        assertThat(withValues).contains("\"allowedValues\":[\"Alice\"]");
    }
}
