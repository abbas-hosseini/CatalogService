package com.example.webapp.catalog;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import java.util.*;

@RestController
@RequestMapping("/api")
public class CatalogController {
    private final CatalogService service;
    public CatalogController(CatalogService service) { this.service = service; }

    @GetMapping("/summary")
    public Map<String, Long> summary() { return service.counts(); }

    @GetMapping("/{resource}")
    public List<Map<String, Object>> list(@PathVariable String resource) { return service.list(Catalog.fromPath(resource)); }

    @DeleteMapping("/{resource}/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable String resource, @PathVariable long id) { service.delete(Catalog.fromPath(resource), id); }

    @PostMapping("/factors") @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Long> createFactor(@Valid @RequestBody Requests.TreeItem r) { return saved(service.saveTree(Catalog.FACTORS, null, r)); }
    @PutMapping("/factors/{id}")
    public Map<String, Long> updateFactor(@PathVariable long id, @Valid @RequestBody Requests.TreeItem r) { return saved(service.saveTree(Catalog.FACTORS, id, r)); }
    @PostMapping("/jobs") @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Long> createJob(@Valid @RequestBody Requests.Job r) { return saved(service.saveJob(null, r)); }
    @PutMapping("/jobs/{id}")
    public Map<String, Long> updateJob(@PathVariable long id, @Valid @RequestBody Requests.Job r) { return saved(service.saveJob(id, r)); }
    @PostMapping("/companies") @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Long> createCompany(@Valid @RequestBody Requests.Company r) { return saved(service.saveCompany(null, r)); }
    @PutMapping("/companies/{id}")
    public Map<String, Long> updateCompany(@PathVariable long id, @Valid @RequestBody Requests.Company r) { return saved(service.saveCompany(id, r)); }
    @PostMapping("/positions") @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Long> createPosition(@Valid @RequestBody Requests.EmployeePosition r) { return saved(service.savePosition(null, r)); }
    @PutMapping("/positions/{id}")
    public Map<String, Long> updatePosition(@PathVariable long id, @Valid @RequestBody Requests.EmployeePosition r) { return saved(service.savePosition(id, r)); }
    @PostMapping("/employees") @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Long> createEmployee(@Valid @RequestBody Requests.Employee r) { return saved(service.saveEmployee(null, r)); }
    @PutMapping("/employees/{id}")
    public Map<String, Long> updateEmployee(@PathVariable long id, @Valid @RequestBody Requests.Employee r) { return saved(service.saveEmployee(id, r)); }
    @PutMapping("/employees/{id}/scores")
    public List<Map<String, Object>> updateEmployeeScores(@PathVariable long id, @Valid @RequestBody Requests.ScoreSheet r) {
        return service.saveEmployeeScores(id, r);
    }
    @PostMapping("/courses") @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Long> createCourse(@Valid @RequestBody Requests.Course r) { return saved(service.saveCourse(null, r)); }
    @PutMapping("/courses/{id}")
    public Map<String, Long> updateCourse(@PathVariable long id, @Valid @RequestBody Requests.Course r) { return saved(service.saveCourse(id, r)); }
    @PostMapping("/trainings") @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Long> createTraining(@Valid @RequestBody Requests.Training r) { return saved(service.saveTraining(null, r)); }
    @PutMapping("/trainings/{id}")
    public Map<String, Long> updateTraining(@PathVariable long id, @Valid @RequestBody Requests.Training r) { return saved(service.saveTraining(id, r)); }
    @PostMapping("/scores") @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Long> createScore(@Valid @RequestBody Requests.EmployeeScore r) { return saved(service.saveScore(null, r)); }
    @PutMapping("/scores/{id}")
    public Map<String, Long> updateScore(@PathVariable long id, @Valid @RequestBody Requests.EmployeeScore r) { return saved(service.saveScore(id, r)); }
    @PostMapping("/requirements") @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Long> createRequirement(@Valid @RequestBody Requests.JobRequirement r) { return saved(service.saveRequirement(null, r)); }
    @PutMapping("/requirements/{id}")
    public Map<String, Long> updateRequirement(@PathVariable long id, @Valid @RequestBody Requests.JobRequirement r) { return saved(service.saveRequirement(id, r)); }

    private Map<String, Long> saved(long id) { return Map.of("id", id); }
}
