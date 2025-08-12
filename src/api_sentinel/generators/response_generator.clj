(ns api-sentinel.generators.response-generator
  (:require [api-sentinel.analyzers.response-analyzer :as analyzer]
            [api-sentinel.analyzers.pattern-detector :as detector]
            [clojure.string :as str]
            [taoensso.timbre :as log]))

(defn generate-from-schema
  "Generate test data based on analyzed schema"
  [schema]
  (case (:type schema)
    :integer (generate-integer-from-schema schema)
    :number (generate-number-from-schema schema)
    :string (generate-string-from-schema schema)
    :boolean (rand-nth [true false])
    :array (generate-array-from-schema schema)
    :object (generate-object-from-schema schema)
    :null nil
    :mixed (generate-from-schema (rand-nth (vec (:possible-types schema))))
    nil))

(defn generate-integer-from-schema
  "Generate integer based on observed patterns"
  [{:keys [min max]}]
  (if (and min max)
    (+ min (rand-int (inc (- max min))))
    (rand-int 1000)))

(defn generate-number-from-schema
  "Generate number based on observed patterns"
  [{:keys [min max]}]
  (if (and min max)
    (+ min (* (rand) (- max min)))
    (rand 1000)))

(defn generate-string-from-schema
  "Generate string based on observed patterns"
  [{:keys [min-length max-length format]}]
  (case format
    :date (str "2024-" (format "%02d" (inc (rand-int 12))) "-" 
               (format "%02d" (inc (rand-int 28))))
    :date-time (str "2024-" (format "%02d" (inc (rand-int 12))) "-" 
                    (format "%02d" (inc (rand-int 28))) "T"
                    (format "%02d" (rand-int 24)) ":"
                    (format "%02d" (rand-int 60)) ":"
                    (format "%02d" (rand-int 60)) "Z")
    :email (str "test" (rand-int 1000) "@example.com")
    :url (str "https://example.com/resource/" (rand-int 1000))
    :uuid (str (java.util.UUID/randomUUID))
    :ipv4 (str (rand-int 256) "." (rand-int 256) "." 
               (rand-int 256) "." (rand-int 256))
    ; Default string generation
    (let [length (if (and min-length max-length)
                   (+ min-length (rand-int (inc (- max-length min-length))))
                   10)
          chars (vec "abcdefghijklmnopqrstuvwxyz0123456789")]
      (apply str (repeatedly length #(rand-nth chars))))))

(defn generate-array-from-schema
  "Generate array based on observed patterns"
  [{:keys [min-items max-items items]}]
  (let [size (if (and min-items max-items)
               (+ min-items (rand-int (inc (- max-items min-items))))
               3)]
    (vec (repeatedly size #(generate-from-schema items)))))

(defn generate-object-from-schema
  "Generate object based on observed patterns"
  [{:keys [properties]}]
  (into {} (map (fn [[k v]]
                  [k (generate-from-schema v)])
                properties)))

(defn generate-test-from-response
  "Generate test case from analyzed response"
  [endpoint analysis]
  (let [{:keys [method path status]} endpoint
        schema (:body-schema analysis)]
    {:id (str "response-based-" (name method) "-" 
              (str/replace path #"[/{}]" "-") "-" 
              (System/currentTimeMillis))
     :description (str "Test based on observed responses for " method " " path)
     :method method
     :path path
     :expected-status status
     :expected-schema (analyzer/schema->openapi schema)
     :test-type :response-based
     :validations (generate-validations analysis)}))

(defn generate-validations
  "Generate validation rules from analysis"
  [analysis]
  (let [schema (:body-schema analysis)]
    (cond-> []
      ; Status validation
      true (conj {:type :status
                  :expected (:status analysis)})
      
      ; Schema validation
      schema (conj {:type :schema
                    :schema (analyzer/schema->openapi schema)})
      
      ; Required fields validation
      (= (:type schema) :object)
      (conj {:type :required-fields
             :fields (analyzer/find-required-fields analysis)})
      
      ; Array bounds validation
      (= (:type schema) :array)
      (conj {:type :array-bounds
             :min (:min-items schema)
             :max (:max-items schema)})
      
      ; Header validation
      (:common-headers analysis)
      (conj {:type :headers
             :required (:common-headers analysis)}))))

(defn generate-boundary-tests
  "Generate boundary test cases based on patterns"
  [endpoint analysis patterns]
  (let [schema (:body-schema analysis)]
    (case (:type schema)
      :integer
      [{:test-type :min-boundary
        :value (:min schema)
        :description "Test minimum integer value"}
       {:test-type :max-boundary
        :value (:max schema)
        :description "Test maximum integer value"}
       {:test-type :below-min
        :value (dec (:min schema))
        :description "Test below minimum value"
        :expected-error true}
       {:test-type :above-max
        :value (inc (:max schema))
        :description "Test above maximum value"
        :expected-error true}]
      
      :string
      [{:test-type :min-length
        :value (apply str (repeat (:min-length schema) "a"))
        :description "Test minimum string length"}
       {:test-type :max-length
        :value (apply str (repeat (:max-length schema) "a"))
        :description "Test maximum string length"}
       {:test-type :too-short
        :value (apply str (repeat (dec (:min-length schema)) "a"))
        :description "Test string too short"
        :expected-error true}
       {:test-type :too-long
        :value (apply str (repeat (inc (:max-length schema)) "a"))
        :description "Test string too long"
        :expected-error true}]
      
      :array
      [{:test-type :min-items
        :value (vec (repeat (:min-items schema) {}))
        :description "Test minimum array items"}
       {:test-type :max-items
        :value (vec (repeat (:max-items schema) {}))
        :description "Test maximum array items"}
       {:test-type :empty-array
        :value []
        :description "Test empty array"
        :expected-error (pos? (:min-items schema))}]
      
      [])))

(defn generate-negative-tests
  "Generate negative test cases based on patterns"
  [endpoint analysis]
  (let [schema (:body-schema analysis)
        tests []]
    (concat
     ; Wrong type tests
     (when (= (:type schema) :string)
       [{:test-type :wrong-type
         :value 123
         :description "Send number instead of string"
         :expected-error true}])
     
     (when (= (:type schema) :number)
       [{:test-type :wrong-type
         :value "not-a-number"
         :description "Send string instead of number"
         :expected-error true}])
     
     (when (= (:type schema) :array)
       [{:test-type :wrong-type
         :value "not-an-array"
         :description "Send string instead of array"
         :expected-error true}])
     
     (when (= (:type schema) :object)
       [{:test-type :wrong-type
         :value "not-an-object"
         :description "Send string instead of object"
         :expected-error true}
        {:test-type :missing-required
         :value {}
         :description "Send empty object missing required fields"
         :expected-error true}])
     
     ; Null tests for non-nullable fields
     (when (not (contains? #{:null :mixed} (:type schema)))
       [{:test-type :null-value
         :value nil
         :description "Send null for non-nullable field"
         :expected-error true}]))))

(defn generate-data-driven-tests
  "Generate data-driven tests from multiple response examples"
  [responses]
  (let [analyzed (analyzer/analyze-multiple-responses responses)]
    (mapcat (fn [[endpoint analysis]]
              (let [base-test (generate-test-from-response endpoint analysis)
                    boundary-tests (generate-boundary-tests endpoint analysis nil)
                    negative-tests (generate-negative-tests endpoint analysis)]
                (concat [base-test]
                        (map #(merge base-test %) boundary-tests)
                        (map #(merge base-test %) negative-tests))))
            analyzed)))

(defn generate-pattern-based-tests
  "Generate tests based on detected patterns"
  [patterns endpoint]
  (cond
    ; Enum pattern tests
    (:is-enum patterns)
    (map (fn [value]
           {:test-type :enum-value
            :value value
            :description (str "Test with enum value: " value)})
         (:values patterns))
    
    ; Date pattern tests
    (= :date (:type patterns))
    [{:test-type :valid-date
      :value (case (:format patterns)
               :date "2024-12-31"
               :date-time "2024-12-31T23:59:59Z"
               :us-date "12/31/2024"
               :timestamp-millis (str (System/currentTimeMillis))
               "2024-01-01")
      :description "Test with valid date format"}
     {:test-type :invalid-date
      :value "not-a-date"
      :description "Test with invalid date format"
      :expected-error true}]
    
    ; ID pattern tests
    (= :uuid (:format patterns))
    [{:test-type :valid-uuid
      :value (str (java.util.UUID/randomUUID))
      :description "Test with valid UUID"}
     {:test-type :invalid-uuid
      :value "not-a-uuid"
      :description "Test with invalid UUID"
      :expected-error true}]
    
    ; Numeric pattern tests
    (:range patterns)
    [{:test-type :min-value
      :value (get-in patterns [:range :min])
      :description "Test with minimum observed value"}
     {:test-type :max-value
      :value (get-in patterns [:range :max])
      :description "Test with maximum observed value"}
     {:test-type :median-value
      :value (get-in patterns [:distribution :median])
      :description "Test with median value"}]
    
    []))

(defn generate-regression-tests
  "Generate regression tests from successful responses"
  [successful-responses]
  (map-indexed
   (fn [idx response]
     {:id (str "regression-" idx "-" (System/currentTimeMillis))
      :description "Regression test from captured response"
      :method (get-in response [:request-info :method])
      :path (get-in response [:request-info :path])
      :parameters (get-in response [:request-info :parameters])
      :request-body (get-in response [:request-info :body])
      :expected-response {:status (:status response)
                          :body-schema (analyzer/analyze-type (:body response))
                          :headers (:headers response)}
      :test-type :regression})
   (filter #(< (:status %) 400) successful-responses)))

(defn generate-performance-tests
  "Generate performance tests based on response time analysis"
  [responses]
  (let [perf-stats (analyzer/analyze-response-times responses)]
    (when perf-stats
      [{:test-type :performance-baseline
        :description "Verify response time within baseline"
        :max-response-time (:p95 perf-stats)
        :expected-response-time (:median perf-stats)}
       {:test-type :performance-stress
        :description "Stress test with multiple concurrent requests"
        :concurrent-requests 10
        :max-response-time (* 2 (:p95 perf-stats))}])))

(defn generate-comprehensive-suite
  "Generate comprehensive test suite from responses"
  [responses & {:keys [include-regression include-performance]
                 :or {include-regression true
                      include-performance true}}]
  (let [analyzed (analyzer/analyze-multiple-responses responses)
        report (analyzer/create-analysis-report responses)]
    {:metadata {:generated-from "response-analysis"
                :timestamp (java.util.Date.)
                :total-responses-analyzed (count responses)
                :unique-endpoints (count analyzed)}
     :test-cases (concat
                  ; Basic tests from analysis
                  (generate-data-driven-tests responses)
                  
                  ; Pattern-based tests
                  (mapcat (fn [[endpoint analysis]]
                            (let [patterns (detector/detect-value-patterns
                                            (map :body (filter #(= endpoint
                                                                    [(:method (:request-info %))
                                                                     (:path (:request-info %))
                                                                     (:status %)])
                                                               responses)))]
                              (generate-pattern-based-tests patterns endpoint)))
                          analyzed)
                  
                  ; Regression tests
                  (when include-regression
                    (generate-regression-tests responses))
                  
                  ; Performance tests
                  (when include-performance
                    (generate-performance-tests responses)))
     :analysis-report report}))
