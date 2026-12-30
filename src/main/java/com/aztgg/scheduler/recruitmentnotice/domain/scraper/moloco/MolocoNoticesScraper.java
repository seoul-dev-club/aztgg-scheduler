package com.aztgg.scheduler.recruitmentnotice.domain.scraper.moloco;

import com.aztgg.scheduler.global.asset.PredefinedCorporate;
import com.aztgg.scheduler.global.logging.AppLogger;
import com.aztgg.scheduler.recruitmentnotice.domain.scraper.Scraper;
import com.aztgg.scheduler.recruitmentnotice.domain.scraper.dto.RecruitmentNoticeDto;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.*;
import java.util.stream.Collectors;

public class MolocoNoticesScraper implements Scraper<List<RecruitmentNoticeDto>> {

    private final RestClient molocoCareersPublicRestClient;

    public MolocoNoticesScraper(RestClient molocoCareersPublicRestClient) {
        this.molocoCareersPublicRestClient = molocoCareersPublicRestClient;
    }

    /**
     * 몰로코 공고 스크랩
     * @return 몰로코 공고 스크랩 목록
     * */
    @Override
    public List<RecruitmentNoticeDto> scrap() throws IOException {
        try {
            AppLogger.infoLog("Starting to scrape Moloco job postings");

            // Greenhouse 부서 정보로 카테고리 매핑 (jobId -> 부서명)
            Map<Long, Set<String>> jobCategories = fetchJobCategories();

            // API에서 job 정보를 가져옴
            MolocoJobsApiResponseDto response = molocoCareersPublicRestClient.get()
                    .uri("/jobs?content=false")
                    .retrieve()
                    .body(MolocoJobsApiResponseDto.class);

            if (response == null || response.jobs() == null) {
                AppLogger.warnLog("No job data received from Moloco API");
                return new ArrayList<>();
            }

            List<RecruitmentNoticeDto> jobs = response.jobs().stream()
                    .map(job -> convertToRecruitmentNotice(job, jobCategories))
                    .collect(Collectors.toList());

            AppLogger.infoLog("Successfully scraped {} jobs from Moloco", jobs.size());
            return jobs;

        } catch (Exception e) {
            AppLogger.errorLog("Failed to fetch jobs from Moloco API. Error: {}", e);
            return new ArrayList<>();
        }
    }

    private Map<Long, Set<String>> fetchJobCategories() {
        try {
            MolocoDepartmentsApiResponseDto response = molocoCareersPublicRestClient.get()
                    .uri("/departments")
                    .retrieve()
                    .body(MolocoDepartmentsApiResponseDto.class);

            Map<Long, Set<String>> categories = new HashMap<>();
            if (response == null || response.departments() == null) {
                return categories;
            }

            for (DepartmentDto department : response.departments()) {
                if (department.name() == null || department.name().isBlank() || department.jobs() == null) {
                    continue;
                }
                String category = department.name().trim();
                for (DepartmentJobDto job : department.jobs()) {
                    categories.computeIfAbsent(job.id(), k -> new HashSet<>()).add(category);
                }
            }
            return categories;
        } catch (Exception e) {
            AppLogger.warnLog("Failed to fetch job departments from Moloco API: {}", e.getMessage());
            return Collections.emptyMap();
        }
    }

    private RecruitmentNoticeDto convertToRecruitmentNotice(MolocoJobDto job, Map<Long, Set<String>> jobCategories) {
        LocalDateTime startAt = job.firstPublished() != null ?
            job.firstPublished().atZoneSameInstant(ZoneOffset.UTC).toLocalDateTime() : null;
        LocalDateTime endAt = job.updatedAt() != null ?
            job.updatedAt().atZoneSameInstant(ZoneOffset.UTC).toLocalDateTime() : null;

        Set<String> categories = new HashSet<>(jobCategories.getOrDefault(job.id(), Set.of()));

        return RecruitmentNoticeDto.builder()
                .jobOfferTitle(job.title())
                .url(job.absoluteUrl())
                .categories(categories)
                .corporateCodes(Set.of(PredefinedCorporate.MOLOCO.name()))
                .startAt(startAt)
                .endAt(endAt)
                .build();
    }

    private record MolocoJobsApiResponseDto(List<MolocoJobDto> jobs, MetaDto meta) {}

    private record MetaDto(Integer total) {}

    private record MolocoJobDto(
            Long id,
            String title,
            @JsonProperty("absolute_url") String absoluteUrl,
            @JsonProperty("company_name") String companyName,
            LocationDto location,
            @JsonProperty("first_published") OffsetDateTime firstPublished,
            @JsonProperty("updated_at") OffsetDateTime updatedAt
    ) {}

    private record LocationDto(String name) {}

    private record MolocoDepartmentsApiResponseDto(List<DepartmentDto> departments) {}

    private record DepartmentDto(Long id, String name, List<DepartmentJobDto> jobs) {}

    private record DepartmentJobDto(Long id) {}
}
