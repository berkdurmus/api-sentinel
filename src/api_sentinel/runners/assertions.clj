(ns api-sentinel.runners.assertions
  (:require [clojure.string :as str]
            [cheshire.core :as json]))

(defn assert-status
  "Assert HTTP status code"
  [response expected-status]
  (let [actual-status (:status response)
        expected (if (sequential? expected-status)
                   expected-status
                   [expected-status])
        passed? (some #{actual-status} expected)]
    {:type :status
     :passed? passed?
     :expected expected
     :actual actual-status
     :message (if passed?
                (str "Status code " actual-status " is valid")
                (str "Expected status " expected " but got " actual-status))}))

(defn assert-header
  "Assert presence and value of header"
  [response header-name expected-value]
  (let [headers (:headers response)
        actual-value (get headers header-name)]
    (cond
      (nil? expected-value)
      {:type :header-presence
       :passed? (contains? headers header-name)
       :expected (str "Header '" header-name "' to be present")
       :actual (if (contains? headers header-name)
                 "Present"
                 "Not present")
       :message (if (contains? headers header-name)
                  (str "Header '" header-name "' is present")
                  (str "Header '" header-name "' is missing"))}
      
      (fn? expected-value)
      {:type :header-predicate
       :passed? (expected-value actual-value)
       :expected (str "Header '" header-name "' to satisfy predicate")
       :actual actual-value
       :message (if (expected-value actual-value)
                  (str "Header '" header-name "' satisfies predicate")
                  (str "Header '" header-name "' does not satisfy predicate"))}
      
      :else
      {:type :header-value
       :passed? (= actual-value expected-value)
       :expected expected-value
       :actual actual-value
       :message (if (= actual-value expected-value)
                  (str "Header '" header-name "' has correct value")
                  (str "Header '" header-name "' mismatch"))})))

(defn assert-body-field
  "Assert field in response body"
  [body field-path expected-value]
  (let [path-keys (if (string? field-path)
                    (map keyword (str/split field-path #"\."))
                    field-path)
        actual-value (get-in body path-keys)]
    {:type :body-field
     :field field-path
     :passed? (= actual-value expected-value)
     :expected expected-value
     :actual actual-value
     :message (if (= actual-value expected-value)
                (str "Field " field-path " has correct value")
                (str "Field " field-path " mismatch"))}))

(defn assert-body-schema
  "Assert response body matches schema"
  [body schema]
  (letfn [(validate-type [value expected-type]
            (case expected-type
              "string" (string? value)
              "number" (number? value)
              "integer" (integer? value)
              "boolean" (boolean? value)
              "array" (sequential? value)
              "object" (map? value)
              true))
          
          (validate-value [value schema-def path]
            (cond
              (and (:required? schema-def) (nil? value))
              [{:path path :error "Required field is missing"}]
              
              (and (not (:nullable? schema-def)) (nil? value))
              [{:path path :error "Non-nullable field is null"}]
              
              (and value (:type schema-def)
                   (not (validate-type value (:type schema-def))))
              [{:path path
                :error (str "Type mismatch: expected " (:type schema-def)
                            " but got " (type value))}]
              
              (and (:enum schema-def)
                   (not (contains? (set (:enum schema-def)) value)))
              [{:path path
                :error (str "Value not in enum: " value)}]
              
              (and (:min schema-def) (number? value)
                   (< value (:min schema-def)))
              [{:path path
                :error (str "Value " value " is less than minimum " (:min schema-def))}]
              
              (and (:max schema-def) (number? value)
                   (> value (:max schema-def)))
              [{:path path
                :error (str "Value " value " is greater than maximum " (:max schema-def))}]
              
              (and (:min-length schema-def) (string? value)
                   (< (count value) (:min-length schema-def)))
              [{:path path
                :error (str "String length " (count value)
                            " is less than minimum " (:min-length schema-def))}]
              
              (and (:max-length schema-def) (string? value)
                   (> (count value) (:max-length schema-def)))
              [{:path path
                :error (str "String length " (count value)
                            " is greater than maximum " (:max-length schema-def))}]
              
              (and (:properties schema-def) (map? value))
              (mapcat (fn [[prop-name prop-schema]]
                        (validate-value (get value prop-name)
                                        prop-schema
                                        (conj path prop-name)))
                      (:properties schema-def))
              
              (and (:items schema-def) (sequential? value))
              (mapcat (fn [idx item]
                        (validate-value item (:items schema-def) (conj path idx)))
                      (range (count value))
                      value)
              
              :else []))]
    
    (let [errors (validate-value body schema [])]
      {:type :body-schema
       :passed? (empty? errors)
       :errors errors
       :message (if (empty? errors)
                  "Body matches schema"
                  (str "Schema validation failed: " (count errors) " errors"))})))

(defn assert-response-time
  "Assert response time is within limit"
  [response max-duration]
  (let [actual-duration (:duration response)]
    {:type :response-time
     :passed? (<= actual-duration max-duration)
     :expected (str "Response time <= " max-duration "ms")
     :actual (str actual-duration "ms")
     :message (if (<= actual-duration max-duration)
                (str "Response time " actual-duration "ms is acceptable")
                (str "Response time " actual-duration "ms exceeds limit of " max-duration "ms"))}))

(defn assert-contains
  "Assert response body contains string/pattern"
  [response pattern]
  (let [body (if (string? (:body response))
               (:body response)
               (json/generate-string (:body response)))
        pattern-re (if (string? pattern)
                     (re-pattern (java.util.regex.Pattern/quote pattern))
                     pattern)
        found? (re-find pattern-re body)]
    {:type :contains
     :passed? (boolean found?)
     :expected (str "Body to contain: " pattern)
     :actual (if found? "Found" "Not found")
     :message (if found?
                (str "Body contains expected pattern")
                (str "Pattern not found in body"))}))

(defn assert-json-path
  "Assert value at JSON path"
  [body json-path expected-value]
  ; Simplified JSON path - just supports dot notation for now
  (let [path-keys (map keyword (str/split json-path #"\."))
        actual-value (get-in body path-keys)]
    {:type :json-path
     :path json-path
     :passed? (= actual-value expected-value)
     :expected expected-value
     :actual actual-value
     :message (if (= actual-value expected-value)
                (str "JSON path " json-path " has correct value")
                (str "JSON path " json-path " mismatch"))}))

(defn assert-custom
  "Run custom assertion function"
  [response predicate-fn description]
  (let [result (try
                 (predicate-fn response)
                 (catch Exception e
                   {:error (.getMessage e)}))]
    {:type :custom
     :description description
     :passed? (if (map? result) (:passed? result) (boolean result))
     :message (if (map? result)
                (:message result)
                (if result
                  (str "Custom assertion passed: " description)
                  (str "Custom assertion failed: " description)))}))

(defn run-assertions
  "Run all assertions for a response"
  [response expected]
  (let [assertions (atom [])]
    
    ; Status assertion
    (when-let [expected-status (:status expected)]
      (swap! assertions conj (assert-status response expected-status)))
    
    ; Header assertions
    (when-let [expected-headers (:headers expected)]
      (doseq [[header-name expected-value] expected-headers]
        (swap! assertions conj (assert-header response header-name expected-value))))
    
    ; Body field assertions
    (when-let [expected-fields (:body-fields expected)]
      (doseq [[field-path expected-value] expected-fields]
        (swap! assertions conj (assert-body-field (:body response) field-path expected-value))))
    
    ; Schema assertion
    (when-let [expected-schema (:schema expected)]
      (swap! assertions conj (assert-body-schema (:body response) expected-schema)))
    
    ; Response time assertion
    (when-let [max-response-time (:max-response-time expected)]
      (swap! assertions conj (assert-response-time response max-response-time)))
    
    ; Contains assertion
    (when-let [contains-pattern (:contains expected)]
      (swap! assertions conj (assert-contains response contains-pattern)))
    
    ; JSON path assertions
    (when-let [json-paths (:json-paths expected)]
      (doseq [[path expected-value] json-paths]
        (swap! assertions conj (assert-json-path (:body response) path expected-value))))
    
    ; Custom assertions
    (when-let [custom-assertions (:custom expected)]
      (doseq [{:keys [predicate description]} custom-assertions]
        (swap! assertions conj (assert-custom response predicate description))))
    
    @assertions))

(defn summarize-assertions
  "Summarize assertion results"
  [assertions]
  (let [total (count assertions)
        passed (count (filter :passed? assertions))
        failed (- total passed)
        by-type (group-by :type assertions)]
    {:total total
     :passed passed
     :failed failed
     :pass-rate (if (zero? total) 1.0 (float (/ passed total)))
     :by-type (into {}
                    (map (fn [[type asserts]]
                           [type {:total (count asserts)
                                  :passed (count (filter :passed? asserts))
                                  :failed (count (remove :passed? asserts))}])
                         by-type))
     :failures (filter (complement :passed?) assertions)}))
