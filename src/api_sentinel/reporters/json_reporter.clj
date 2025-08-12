(ns api-sentinel.reporters.json-reporter
  (:require [cheshire.core :as json]
            [clojure.java.io :as io]))

(defn sanitize-result
  "Remove non-serializable data from test result"
  [result]
  (-> result
      (update :response dissoc :exception)
      (update :request dissoc :base-url)))

(defn generate-report
  "Generate JSON report from test results"
  [results]
  (let [report {:metadata {:timestamp (.toISOString (java.time.Instant/now))
                           :tool "API Sentinel"
                           :version "0.1.0-SNAPSHOT"}
                :summary (:summary results)
                :suite-info (:suite-info results)
                :statistics {:total-tests (:total-tests results)
                             :passed-tests (:passed-tests results)
                             :failed-tests (:failed-tests results)
                             :pass-rate (if (zero? (:total-tests results))
                                          0
                                          (float (/ (:passed-tests results)
                                                    (:total-tests results))))}
                :test-results (map sanitize-result (:test-results results))
                :failures (map (fn [result]
                                 {:test-id (:test-id result)
                                  :operation-id (:operation-id result)
                                  :test-type (:test-type result)
                                  :request {:method (:method (:request result))
                                            :path (:path (:request result))}
                                  :response {:status (:status (:response result))
                                             :error (:error (:response result))}
                                  :failed-assertions (filter (complement :passed?)
                                                              (:assertions result))})
                               (filter (complement :passed?) (:test-results results)))}]
    (json/generate-string report {:pretty true})))

(defn save-report
  "Save JSON report to file"
  [results file-path]
  (let [report (generate-report results)]
    (spit file-path report)
    (println "JSON report saved to:" file-path)))
