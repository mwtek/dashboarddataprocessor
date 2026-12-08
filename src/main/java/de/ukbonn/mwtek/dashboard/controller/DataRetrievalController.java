/*
 * Copyright (C) 2021 University Hospital Bonn - All Rights Reserved You may use, distribute and
 * modify this code under the GPL 3 license. THERE IS NO WARRANTY FOR THE PROGRAM, TO THE EXTENT
 * PERMITTED BY APPLICABLE LAW. EXCEPT WHEN OTHERWISE STATED IN WRITING THE COPYRIGHT HOLDERS AND/OR
 * OTHER PARTIES PROVIDE THE PROGRAM “AS IS” WITHOUT WARRANTY OF ANY KIND, EITHER EXPRESSED OR
 * IMPLIED, INCLUDING, BUT NOT LIMITED TO, THE IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR
 * A PARTICULAR PURPOSE. THE ENTIRE RISK AS TO THE QUALITY AND PERFORMANCE OF THE PROGRAM IS WITH
 * YOU. SHOULD THE PROGRAM PROVE DEFECTIVE, YOU ASSUME THE COST OF ALL NECESSARY SERVICING, REPAIR
 * OR CORRECTION. IN NO EVENT UNLESS REQUIRED BY APPLICABLE LAW OR AGREED TO IN WRITING WILL ANY
 * COPYRIGHT HOLDER, OR ANY OTHER PARTY WHO MODIFIES AND/OR CONVEYS THE PROGRAM AS PERMITTED ABOVE,
 * BE LIABLE TO YOU FOR DAMAGES, INCLUDING ANY GENERAL, SPECIAL, INCIDENTAL OR CONSEQUENTIAL DAMAGES
 * ARISING OUT OF THE USE OR INABILITY TO USE THE PROGRAM (INCLUDING BUT NOT LIMITED TO LOSS OF DATA
 * OR DATA BEING RENDERED INACCURATE OR LOSSES SUSTAINED BY YOU OR THIRD PARTIES OR A FAILURE OF THE
 * PROGRAM TO OPERATE WITH ANY OTHER PROGRAMS), EVEN IF SUCH HOLDER OR OTHER PARTY HAS BEEN ADVISED
 * OF THE POSSIBILITY OF SUCH DAMAGES. You should have received a copy of the GPL 3 license with *
 * this file. If not, visit http://www.gnu.de/documents/gpl-3.0.en.html
 */
package de.ukbonn.mwtek.dashboard.controller;

import static de.ukbonn.mwtek.dashboard.controller.UkbModelController.generateUkbModelData;
import static de.ukbonn.mwtek.dashboardlogic.enums.DataItemContext.ACRIBIS;
import static de.ukbonn.mwtek.dashboardlogic.enums.DataItemContext.BCT;
import static de.ukbonn.mwtek.dashboardlogic.enums.DataItemContext.COVID;
import static de.ukbonn.mwtek.dashboardlogic.enums.DataItemContext.INFLUENZA;
import static de.ukbonn.mwtek.dashboardlogic.enums.DataItemContext.KIDS_RADAR;
import static de.ukbonn.mwtek.dashboardlogic.enums.DataItemContext.KIDS_RADAR_KJP;
import static de.ukbonn.mwtek.dashboardlogic.enums.DataItemContext.KIDS_RADAR_PED;
import static de.ukbonn.mwtek.dashboardlogic.enums.DataItemContext.SNID;
import static de.ukbonn.mwtek.dashboardlogic.enums.DataItemContext.UKB_MODEL;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import de.ukbonn.mwtek.dashboard.DashboardApplication;
import de.ukbonn.mwtek.dashboard.configuration.AcuwaveSearchConfiguration;
import de.ukbonn.mwtek.dashboard.configuration.AcuwaveServerRestConfiguration;
import de.ukbonn.mwtek.dashboard.configuration.CustomGlobalConfiguration;
import de.ukbonn.mwtek.dashboard.configuration.CustomProviderConfiguration;
import de.ukbonn.mwtek.dashboard.configuration.DataItemsConfiguration;
import de.ukbonn.mwtek.dashboard.configuration.FhirSearchConfiguration;
import de.ukbonn.mwtek.dashboard.configuration.FhirServerRestConfiguration;
import de.ukbonn.mwtek.dashboard.configuration.ReportsConfiguration;
import de.ukbonn.mwtek.dashboard.configuration.VariantConfiguration;
import de.ukbonn.mwtek.dashboard.enums.ServerTypeEnum;
import de.ukbonn.mwtek.dashboard.exceptions.SearchException;
import de.ukbonn.mwtek.dashboard.misc.ConfigurationTransformer;
import de.ukbonn.mwtek.dashboard.misc.LoggingHelper;
import de.ukbonn.mwtek.dashboard.misc.ProcessTimer;
import de.ukbonn.mwtek.dashboard.services.AbstractDataRetrievalService;
import de.ukbonn.mwtek.dashboard.services.AcuwaveDataRetrievalService;
import de.ukbonn.mwtek.dashboard.services.AcuwaveSearchService;
import de.ukbonn.mwtek.dashboard.services.FhirDataRetrievalService;
import de.ukbonn.mwtek.dashboard.services.FhirSearchService;
import de.ukbonn.mwtek.dashboard.services.ProviderService;
import de.ukbonn.mwtek.dashboardlogic.enums.DataItemContext;
import de.ukbonn.mwtek.dashboardlogic.models.DiseaseDataItem;
import de.ukbonn.mwtek.dashboardlogic.predictiondata.ukb.renalreplacement.RenalReplacementRiskDataGenerator;
import de.ukbonn.mwtek.dashboardlogic.predictiondata.ukb.renalreplacement.enums.RenalReplacementRiskParameters;
import de.ukbonn.mwtek.dashboardlogic.predictiondata.ukb.renalreplacement.models.CoreBaseDataItem;
import de.ukbonn.mwtek.dashboardlogic.settings.InputCodeSettings;
import de.ukbonn.mwtek.dashboardlogic.settings.QualitativeLabCodesSettings;
import de.ukbonn.mwtek.utilities.generic.time.DateTools;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;

/**
 * Controller class for the "/createJson" REST endpoint with the main method to create the Json
 * specification for the Corona Dashboard.
 *
 * @author <a href="mailto:david.meyers@ukbonn.de">David Meyers</a>
 */
@Slf4j
@Controller
@RequestMapping("/createJson")
public class DataRetrievalController {

  /**
   * Number of days since discharge for which the data should be loaded from reporting instead of
   * from Clapp
   */
  public static final int DAYS_DIFFERENCE = 3;

  public static final String WORKFLOW_ABORTED = "Workflow aborted: ";
  public static final String CURRENT_DATASET_VERSION = "0.5.7";
  public static final String CURRENT_DDP_VERSION = "0.5.7+update.10";
  public static final String FILE_GENERATOR = "ddp";
  public static final String EXPORT_TIMESTAMP = "exporttimestamp";
  public static final String DDP_VERSION = "ddp_version";
  public static final String FILE_GENERATED_BY = "file_generated_by";
  public static final String AUTHOR = "author";
  public static final String DASHBOARD_DATASET_VERSION = "dashboard_dataset_version";
  public static final String PROVIDER = "provider";
  public static final String DATA_ITEMS = "dataitems";
  Logger logger = LoggerFactory.getLogger(DashboardApplication.class);

  private final AcuwaveSearchService acuwaveSearchService;
  private final FhirSearchService fhirSearchService;

  private final ProviderService providerService;
  @Autowired private CustomGlobalConfiguration customGlobalConfiguration;
  @Autowired private CustomProviderConfiguration customProviderConfiguration;
  @Autowired private DataItemsConfiguration exclDataItems;
  @Autowired private FhirSearchConfiguration fhirSearchConfiguration;
  @Autowired private FhirServerRestConfiguration fhirServerRestConfiguration;
  @Autowired private ReportsConfiguration reportConfiguration;
  @Autowired private AcuwaveServerRestConfiguration acuwaveServerConfiguration;
  @Autowired private AcuwaveSearchConfiguration acuwaveSearchConfiguration;
  @Autowired private VariantConfiguration variantConfiguration;

  @Autowired
  public DataRetrievalController(
      AcuwaveSearchService acuwaveSearchService,
      FhirSearchService fhirSearchService,
      ProviderService providerService) {
    this.acuwaveSearchService = acuwaveSearchService;
    this.fhirSearchService = fhirSearchService;
    this.providerService = providerService;
  }

  /** The result size of the REST response */
  protected long resultSize = 0;

  protected InputStream resultStream = null;

  /**
   * REST endpoint (/createJson) that handles FHIR server data retrieval as well as processing in
   * Ukb resources, calling dashboard logic and providing Json output.
   *
   * @return String with the json corona dashboard specification or alternatively an error message
   */
  @GetMapping
  public ResponseEntity<String> createJson(@RequestParam(required = false) List<String> scopes) {

    // initialize new request
    ObjectMapper mapper = new ObjectMapper();
    ObjectNode result = new ObjectMapper().createObjectNode();

    // Result
    List<DiseaseDataItem> dataItems = new ArrayList<>();

    // timer for benchmarking purposes
    ProcessTimer processTimer = new ProcessTimer();

    boolean benchMarkRun = false;

    resultStream = null;

    // Determine the data retrieval service for the server type used
    AbstractDataRetrievalService dataRetrievalService = determineDataRetrievalService();

    var config = dataRetrievalService.getCustomGlobalConfiguration();
    // Checking if any scope is activated via rest parametrization -> if so, overwrite the yaml
    // settings
    boolean anyScopeActivated =
        Stream.of(
                COVID,
                INFLUENZA,
                KIDS_RADAR,
                KIDS_RADAR_PED,
                KIDS_RADAR_KJP,
                UKB_MODEL,
                ACRIBIS,
                BCT,
                SNID)
            .anyMatch(scope -> isScopeActivatedViaParameters(scopes, scope));

    boolean generateCovidData =
        shouldGenerate(COVID, config.getGenerateCovidData(), scopes, anyScopeActivated);
    boolean generateInfluenzaData =
        shouldGenerate(INFLUENZA, config.getGenerateInfluenzaData(), scopes, anyScopeActivated);
    // generateKidsRadarData = kiradar ped AND kjp data
    boolean generateKidsRadarData =
        shouldGenerate(KIDS_RADAR, config.getGenerateKidsRadarData(), scopes, anyScopeActivated);
    boolean generateKidsRadarPedData =
        shouldGenerate(
            KIDS_RADAR_PED, config.getGenerateKidsRadarPedData(), scopes, anyScopeActivated);
    boolean generateKidsRadarKjpData =
        shouldGenerate(
            KIDS_RADAR_KJP, config.getGenerateKidsRadarKjpData(), scopes, anyScopeActivated);
    boolean generateUkbRenalReplacementModelData =
        shouldGenerate(
            UKB_MODEL, config.getGenerateUkbRenalReplacementModelData(), scopes, anyScopeActivated);
    boolean generateAcribisData =
        shouldGenerate(ACRIBIS, config.getGenerateAcribisData(), scopes, anyScopeActivated);
    boolean generateBctData =
        shouldGenerate(BCT, config.getGenerateBctData(), scopes, anyScopeActivated);
    boolean generateSnidData =
        shouldGenerate(SNID, config.getGenerateSnidData(), scopes, anyScopeActivated);

    // If custom codes are set in the yaml file -> update the default values.
    InputCodeSettings inputCodeSettings =
        ConfigurationTransformer.extractInputCodeSettings(dataRetrievalService);

    QualitativeLabCodesSettings qualitativeLabCodesSettings =
        ConfigurationTransformer.extractQualitativeLabCodesSettings(dataRetrievalService);

    try {
      // Starting with the calculation of the prediction models to release the memory right after.
      if (generateUkbRenalReplacementModelData) {
        Map<RenalReplacementRiskParameters, List<CoreBaseDataItem>>
            renalReplacementModelParameterSetMap =
                generateUkbModelData(
                    benchMarkRun,
                    dataRetrievalService,
                    processTimer,
                    customGlobalConfiguration.getServerType());

        // Postprocessing
        if (renalReplacementModelParameterSetMap != null) {
          dataItems.addAll(
              RenalReplacementRiskDataGenerator.generateDataItems(
                  renalReplacementModelParameterSetMap));
        }
      }

      if (generateCovidData) {
        dataItems.addAll(
            CovidDataController.generateData(
                COVID,
                dataRetrievalService,
                reportConfiguration,
                processTimer,
                customGlobalConfiguration,
                customProviderConfiguration,
                variantConfiguration,
                inputCodeSettings,
                qualitativeLabCodesSettings,
                exclDataItems,
                result));
        // End workflow if no resources were found
        if (LoggingHelper.gotWorkflowAborted(COVID)) {
          // Reset of the error level
          LoggingHelper.resetAbortStatus();
          return new ResponseEntity<>(LoggingHelper.getAbortMessage(), HttpStatus.NO_CONTENT);
        }
      }

      if (generateInfluenzaData) {
        dataItems.addAll(
            InfluenzaDataController.generateData(
                INFLUENZA,
                dataRetrievalService,
                reportConfiguration,
                processTimer,
                customGlobalConfiguration,
                customProviderConfiguration,
                variantConfiguration,
                inputCodeSettings,
                qualitativeLabCodesSettings,
                exclDataItems,
                result));
        // End workflow if no resources were found
        if (LoggingHelper.gotWorkflowAborted(INFLUENZA)) {
          // Reset of the error level
          LoggingHelper.resetAbortStatus();
          return new ResponseEntity<>(LoggingHelper.getAbortMessage(), HttpStatus.NO_CONTENT);
        }
      }

      // Determine which contexts to generate
      Set<DataItemContext> dataItemContexts =
          buildKidsRadarContexts(
              generateKidsRadarData, generateKidsRadarPedData, generateKidsRadarKjpData);

      // Only run workflow if at least one relevant context exists
      if (!dataItemContexts.isEmpty()) {
        dataItems.addAll(
            KiRaDataController.generateData(
                dataItemContexts,
                dataRetrievalService,
                reportConfiguration,
                processTimer,
                customGlobalConfiguration,
                customProviderConfiguration,
                variantConfiguration,
                inputCodeSettings,
                qualitativeLabCodesSettings,
                exclDataItems,
                result));

        // End workflow if no resources were found
        if (LoggingHelper.gotWorkflowAborted(KIDS_RADAR)) {
          // Reset of the error level
          LoggingHelper.resetAbortStatus();
          return new ResponseEntity<>(LoggingHelper.getAbortMessage(), HttpStatus.NO_CONTENT);
        }
      }

      if (generateAcribisData) {
        dataItems.addAll(
            AcribisDataController.generateData(
                ACRIBIS,
                dataRetrievalService,
                reportConfiguration,
                processTimer,
                customGlobalConfiguration,
                customProviderConfiguration,
                variantConfiguration,
                inputCodeSettings,
                qualitativeLabCodesSettings,
                exclDataItems,
                result));
        // End workflow if no resources were found
        if (LoggingHelper.gotWorkflowAborted(ACRIBIS)) {
          return new ResponseEntity<>(LoggingHelper.getAbortMessage(), HttpStatus.NO_CONTENT);
        }
      }

      if (generateBctData) {
        dataItems.addAll(
            BctDataController.generateData(
                BCT,
                dataRetrievalService,
                reportConfiguration,
                processTimer,
                customGlobalConfiguration,
                customProviderConfiguration,
                variantConfiguration,
                inputCodeSettings,
                qualitativeLabCodesSettings,
                exclDataItems,
                result));
        // End workflow if no resources were found
        if (LoggingHelper.gotWorkflowAborted(BCT)) {
          return new ResponseEntity<>(LoggingHelper.getAbortMessage(), HttpStatus.NO_CONTENT);
        }
      }

      if (generateSnidData) {
        dataItems.addAll(
            SnidDataController.generateData(
                SNID,
                dataRetrievalService,
                reportConfiguration,
                processTimer,
                customGlobalConfiguration,
                customProviderConfiguration,
                variantConfiguration,
                inputCodeSettings,
                qualitativeLabCodesSettings,
                exclDataItems,
                result));
        // End workflow if no resources were found
        if (LoggingHelper.gotWorkflowAborted(SNID)) {
          return new ResponseEntity<>(LoggingHelper.getAbortMessage(), HttpStatus.NO_CONTENT);
        }
      }

      ArrayNode dataItemsArrayNode = mapper.valueToTree(dataItems);
      result.putArray(DATA_ITEMS).addAll(dataItemsArrayNode);
      result.put(PROVIDER, this.providerService.provConf.getName());
      result.put(DASHBOARD_DATASET_VERSION, customGlobalConfiguration.getDsdVersion());
      result.put(AUTHOR, this.providerService.provConf.getAuthor());
      result.put(FILE_GENERATED_BY, FILE_GENERATOR);
      result.put(DDP_VERSION, CURRENT_DDP_VERSION);
      result.put(EXPORT_TIMESTAMP, DateTools.getCurrentUnixTime());

      byte[] resultBuffer = result.toString().getBytes(StandardCharsets.UTF_8);
      this.resultSize = resultBuffer.length;
      this.resultStream = new ByteArrayInputStream(resultBuffer);

      return new ResponseEntity<>(result.toString(), HttpStatus.OK);
    } catch (SearchException ex) {
      return handleError(
          ex, "Error occurred while requesting data:", HttpStatus.INTERNAL_SERVER_ERROR);
    } catch (HttpClientErrorException ex) {
      // Wrong credentials
      return handleError(ex, "Connection to the FHIR server failed:", ex.getStatusCode());
    } catch (HttpServerErrorException ex) {
      // Server unavailable
      return handleError(
          ex, "Error in the data retrieval from the FHIR server:", ex.getStatusCode());
    } catch (ResourceAccessException ex) {
      return handleError(
          ex, "Connection to the FHIR/Acuwave server failed:", HttpStatus.SERVICE_UNAVAILABLE);
    } catch (Exception ex) {
      return handleError(ex, "An unexpected error occurred:", HttpStatus.INTERNAL_SERVER_ERROR);
    }
  }

  /**
   * Checks if a specific scope is activated via parameters, given a list of scopes and a data item
   * context.
   *
   * @param scopes a list of scope names, which may include mixed case strings
   * @param dataItemContext the context of the data item to check for activation
   * @return true if the specified data item context is activated by one of the scopes; false
   *     otherwise
   */
  public static boolean isScopeActivatedViaParameters(
      List<String> scopes, DataItemContext dataItemContext) {
    if (scopes == null) {
      return false;
    }

    // Convert all elements of the list to lowercase using Stream API
    List<String> lowerCaseScopes =
        scopes.stream()
            .map(String::toLowerCase) // Convert each element to lowercase
            .toList();

    // Use a switch expression for more concise code
    return switch (dataItemContext) {
      case COVID -> lowerCaseScopes.contains("covid");
      case INFLUENZA -> lowerCaseScopes.contains("influenza");
      case KIDS_RADAR -> lowerCaseScopes.contains("kiradar");
      // May be used in the future to split the kidsradar-context up
      case KIDS_RADAR_PED, KIDS_RADAR_PED_COV, KIDS_RADAR_PED_INFL, KIDS_RADAR_PED_RSV ->
          lowerCaseScopes.contains("kiradar_ped");
      case KIDS_RADAR_KJP, KIDS_RADAR_KJP_NO_ICU -> lowerCaseScopes.contains("kiradar_kjp");
      case UKB_MODEL -> lowerCaseScopes.contains("ukbmodel");
      case ACRIBIS -> lowerCaseScopes.contains("acribis");
      case BCT -> lowerCaseScopes.contains("bct");
      case SNID -> lowerCaseScopes.contains("snid");
    };
  }

  private AbstractDataRetrievalService determineDataRetrievalService() {
    AbstractDataRetrievalService dataRetrievalService;
    if (customGlobalConfiguration.getServerType() == ServerTypeEnum.ACUWAVE) {
      dataRetrievalService =
          new AcuwaveDataRetrievalService(
              acuwaveSearchService,
              this.acuwaveSearchConfiguration,
              this.customGlobalConfiguration);
    } else {
      dataRetrievalService =
          new FhirDataRetrievalService(
              fhirSearchService,
              this.fhirSearchConfiguration,
              this.customGlobalConfiguration,
              this.fhirServerRestConfiguration);
    }
    return dataRetrievalService;
  }

  private ResponseEntity<String> handleError(Exception ex, String errorMessage, HttpStatus status) {
    logger.error(WORKFLOW_ABORTED, ex); // Log the exception stack trace
    return new ResponseEntity<>(errorMessage + "\n\n" + ex.getMessage(), status);
  }

  private ResponseEntity<String> handleError(
      Exception ex, String errorMessage, HttpStatusCode httpStatusCode) {
    logger.error(WORKFLOW_ABORTED, ex); // Log the exception stack trace
    return new ResponseEntity<>(errorMessage + "\n\n" + ex.getMessage(), httpStatusCode);
  }

  private boolean shouldGenerate(
      DataItemContext scope, boolean configFlag, List<String> scopes, boolean anyScopeActivated) {
    return isScopeActivatedViaParameters(scopes, scope) || (!anyScopeActivated && configFlag);
  }

  // Build the set of contexts to generate
  private static Set<DataItemContext> buildKidsRadarContexts(
      boolean generateKidsRadarData,
      boolean generateKidsRadarPedData,
      boolean generateKidsRadarKjpData) {

    // Use EnumSet for enum-backed sets (memory- and performance-friendly)
    EnumSet<DataItemContext> contexts = EnumSet.noneOf(DataItemContext.class);

    if (generateKidsRadarData) {
      // KIDS_RADAR implies both sub-contexts
      contexts.add(DataItemContext.KIDS_RADAR_PED);
      contexts.add(DataItemContext.KIDS_RADAR_KJP);
    } else {
      // Add selected sub-contexts individually
      if (generateKidsRadarPedData) {
        contexts.add(DataItemContext.KIDS_RADAR_PED);
      }
      if (generateKidsRadarKjpData) {
        contexts.add(DataItemContext.KIDS_RADAR_KJP);
      }
    }

    return contexts;
  }
}
