(ns api-sentinel.generators.spec-generator
  (:require [clojure.test.check.generators :as gen]
            [clojure.string :as str]
            [taoensso.timbre :as log]))

(declare generate-value-from-schema generate-invalid-value generate-boundary-value)

(defn generate-string-value
  "Generate string value based on schema constraints"
  [{:keys [enum pattern min-length max-length format example default]}]
  (cond
    example example
    default default
    enum (rand-nth enum)
    pattern (str "test-" (rand-int 1000)) ; Simplified pattern matching
    format (case format
             "email" (str "test" (rand-int 1000) "@example.com")
             "date" "2024-01-15"
             "date-time" "2024-01-15T10:30:00Z"
             "uuid" (str (java.util.UUID/randomUUID))
             "uri" "https://example.com/resource"
             "url" "https://example.com"
             "hostname" "example.com"
             "ipv4" "192.168.1.1"
             "ipv6" "2001:0db8:85a3:0000:0000:8a2e:0370:7334"
             (str "string-" (rand-int 1000)))
    :else (let [min-len (or min-length 1)
                max-len (or max-length 20)
                length (+ min-len (rand-int (inc (- max-len min-len))))
                chars (vec "abcdefghijklmnopqrstuvwxyz0123456789")]
            (apply str (repeatedly length #(rand-nth chars))))))

(defn generate-number-value
  "Generate number value based on schema constraints"
  [{:keys [enum min max example default format]}]
  (cond
    example example
    default default
    enum (rand-nth enum)
    :else (let [min-val (or min 0)
                max-val (or max 1000000)]
            (if (= format "float")
              (+ min-val (* (rand) (- max-val min-val)))
              (+ min-val (rand-int (inc (- max-val min-val))))))))

(defn generate-boolean-value
  "Generate boolean value"
  [{:keys [example default]}]
  (cond
    (some? example) example
    (some? default) default
    :else (rand-nth [true false])))

(defn generate-array-value
  "Generate array value based on schema"
  [{:keys [items min-items max-items example default]}]
  (cond
    example example
    default default
    :else (let [min-size (or min-items 0)
                max-size (or max-items 5)
                size (+ min-size (rand-int (inc (- max-size min-size))))]
            (vec (repeatedly size #(generate-value-from-schema items))))))

(defn generate-object-value
  "Generate object value based on schema"
  [{:keys [properties required example default]}]
  (cond
    example example
    default default
    properties (reduce-kv
                (fn [acc prop-name prop-schema]
                  (if (or (contains? (set required) (if (keyword? prop-name) 
                                                        (name prop-name) 
                                                        prop-name))
                          (> (rand) 0.5)) ; 50% chance for optional fields
                    (assoc acc prop-name (generate-value-from-schema prop-schema))
                    acc))
                {}
                properties)
    :else {}))

(defn generate-value-from-schema
  "Generate a value based on schema definition"
  [schema]
  (when schema
    (case (:type schema)
      "string" (generate-string-value schema)
      "number" (generate-number-value schema)
      "integer" (generate-number-value (assoc schema :format "integer"))
      "boolean" (generate-boolean-value schema)
      "array" (generate-array-value schema)
      "object" (generate-object-value schema)
      nil (if (:properties schema)
            (generate-object-value schema)
            nil)
      nil)))

(defn generate-parameter-values
  "Generate values for operation parameters"
  [parameters test-type]
  (reduce (fn [acc param]
            (let [param-in (keyword (:in param))
                  param-name (:name param)
                  schema (:schema param)
                  value (case test-type
                          :valid (generate-value-from-schema schema)
                          :invalid (generate-invalid-value schema)
                          :boundary (generate-boundary-value schema)
                          :null (if (:nullable? schema) nil (generate-value-from-schema schema))
                          (generate-value-from-schema schema))]
              (when (or (:required? param)
                        (and (= test-type :valid) (> (rand) 0.3)))
                (update acc param-in assoc param-name value))))
          {:path {}
           :query {}
           :header {}
           :cookie {}}
          parameters))

(defn generate-invalid-value
  "Generate invalid value for negative testing"
  [schema]
  (case (:type schema)
    "string" (cond
               (:enum schema) "invalid-enum-value"
               (:min-length schema) ""
               (:max-length schema) (apply str (repeat (+ (:max-length schema) 10) "x"))
               (:pattern schema) "!@#$%^&*()"
               :else 12345) ; Wrong type
    "number" (cond
             (:min schema) (- (:min schema) 100)
             (:max schema) (+ (:max schema) 100)
             :else "not-a-number")
    "integer" "not-an-integer"
    "boolean" "not-a-boolean"
    "array" (if (:min-items schema) [] "not-an-array")
    "object" "not-an-object"
    nil))

(defn generate-boundary-value
  "Generate boundary test values"
  [schema]
  (case (:type schema)
    "string" (cond
               (:min-length schema) (apply str (repeat (:min-length schema) "a"))
               (:max-length schema) (apply str (repeat (:max-length schema) "z"))
               :else "")
    "number" (cond
             (:min schema) (:min schema)
             (:max schema) (:max schema)
             :else 0)
    "integer" (cond
               (:min schema) (:min schema)
               (:max schema) (:max schema)
               :else 0)
    "boolean" true
    "array" (if (:min-items schema)
              (vec (repeat (:min-items schema) (generate-value-from-schema (:items schema))))
              [])
    "object" {}
    nil))

(defn generate-request-body
  "Generate request body based on content schema"
  [request-body test-type]
  (when request-body
    (let [content (:content request-body)
          json-content (get content "application/json")]
      (when json-content
        {:content-type "application/json"
         :body (generate-value-from-schema (:schema json-content))}))))

(defn generate-test-case
  "Generate a single test case for an operation"
  [operation test-type]
  {:id (str (:operation-id operation) "-" (name test-type) "-" (System/currentTimeMillis))
   :operation-id (:operation-id operation)
   :description (str (name test-type) " test for " (:operation-id operation))
   :test-type test-type
   :method (:method operation)
   :path (:path operation)
   :base-url (:base-url operation)
   :parameters (generate-parameter-values (:parameters operation) test-type)
   :request-body (generate-request-body (:request-body operation) test-type)
   :expected-response (case test-type
                        :valid {:status [200 201 204]}
                        :invalid {:status [400 422]}
                        :unauthorized {:status [401]}
                        {:status [200 201 204 400 401 403 404]})})

(defn generate-test-cases-for-operation
  "Generate multiple test cases for a single operation"
  [operation {:keys [test-types num-cases-per-type]
              :or {test-types [:valid :invalid :boundary]
                   num-cases-per-type 3}}]
  (vec
   (for [test-type test-types
         _ (range num-cases-per-type)]
     (generate-test-case operation test-type))))

(defn generate-test-suite
  "Generate complete test suite from parsed OpenAPI spec"
  [parsed-spec options]
  (log/info "Generating test suite from OpenAPI spec")
  (let [operations (:operations parsed-spec)
        test-cases (mapcat #(generate-test-cases-for-operation % options) operations)]
    {:spec-info (:info parsed-spec)
     :timestamp (java.util.Date.)
     :total-operations (count operations)
     :total-test-cases (count test-cases)
     :test-cases test-cases
     :config options}))

(defn filter-test-cases
  "Filter test cases based on criteria"
  [test-cases {:keys [tags operations paths methods test-types]}]
  (cond->> test-cases
    tags (filter #(some (set tags) (:tags %)))
    operations (filter #(contains? (set operations) (:operation-id %)))
    paths (filter #(contains? (set paths) (:path %)))
    methods (filter #(contains? (set methods) (:method %)))
    test-types (filter #(contains? (set test-types) (:test-type %)))))

(defn group-test-cases
  "Group test cases by various criteria"
  [test-cases group-by-key]
  (group-by group-by-key test-cases))

(defn generate-data-driven-tests
  "Generate data-driven tests with multiple input combinations"
  [operation data-sets]
  (for [data data-sets]
    {:id (str (:operation-id operation) "-data-" (hash data))
     :operation-id (:operation-id operation)
     :description (str "Data-driven test for " (:operation-id operation))
     :test-type :data-driven
     :method (:method operation)
     :path (:path operation)
     :base-url (:base-url operation)
     :parameters (merge-with merge
                             (generate-parameter-values (:parameters operation) :valid)
                             (:parameters data))
     :request-body (or (:request-body data)
                       (generate-request-body (:request-body operation) :valid))
     :expected-response (:expected-response data {:status [200 201]})}))
