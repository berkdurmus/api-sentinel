(ns api-sentinel.analyzers.response-analyzer
  (:require [clojure.set :as set]
            [clojure.walk :as walk]
            [taoensso.timbre :as log]))

(defn analyze-type
  "Analyze the type of a value"
  [value]
  (cond
    (nil? value) {:type :null}
    (boolean? value) {:type :boolean}
    (integer? value) {:type :integer
                      :min value
                      :max value}
    (float? value) {:type :number
                    :min value
                    :max value}
    (string? value) {:type :string
                     :min-length (count value)
                     :max-length (count value)
                     :format (detect-string-format value)}
    (sequential? value) {:type :array
                         :min-items (count value)
                         :max-items (count value)
                         :items (when (seq value)
                                  (merge-schemas (map analyze-type value)))}
    (map? value) {:type :object
                  :properties (into {} (map (fn [[k v]]
                                               [k (analyze-type v)])
                                             value))}
    :else {:type :unknown}))

(defn detect-string-format
  "Detect the format of a string value"
  [s]
  (cond
    (re-matches #"^\d{4}-\d{2}-\d{2}$" s) :date
    (re-matches #"^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(.\d{3})?Z?$" s) :date-time
    (re-matches #"^[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\.[a-zA-Z]{2,}$" s) :email
    (re-matches #"^https?://.*" s) :url
    (re-matches #"^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$" s) :uuid
    (re-matches #"^\d{1,3}\.\d{1,3}\.\d{1,3}\.\d{1,3}$" s) :ipv4
    :else nil))

(defn merge-schemas
  "Merge multiple schemas into a single schema"
  [schemas]
  (reduce merge-schema-pair {} schemas))

(defn merge-schema-pair
  "Merge two schemas"
  [schema1 schema2]
  (cond
    (empty? schema1) schema2
    (empty? schema2) schema1
    (not= (:type schema1) (:type schema2)) {:type :mixed
                                              :possible-types #{(:type schema1)
                                                                (:type schema2)}}
    :else
    (case (:type schema1)
      :integer {:type :integer
                :min (min (:min schema1) (:min schema2))
                :max (max (:max schema1) (:max schema2))}
      :number {:type :number
               :min (min (:min schema1) (:min schema2))
               :max (max (:max schema1) (:max schema2))}
      :string {:type :string
               :min-length (min (:min-length schema1) (:min-length schema2))
               :max-length (max (:max-length schema1) (:max-length schema2))
               :format (when (= (:format schema1) (:format schema2))
                         (:format schema1))}
      :array {:type :array
              :min-items (min (:min-items schema1) (:min-items schema2))
              :max-items (max (:max-items schema1) (:max-items schema2))
              :items (merge-schema-pair (:items schema1) (:items schema2))}
      :object {:type :object
               :properties (merge-with merge-schema-pair
                                       (:properties schema1)
                                       (:properties schema2))}
      schema1)))

(defn analyze-response
  "Analyze a single API response"
  [{:keys [status headers body request-info]}]
  {:request-info request-info
   :status status
   :headers (analyze-headers headers)
   :body-schema (analyze-type body)
   :timestamp (System/currentTimeMillis)})

(defn analyze-headers
  "Analyze response headers"
  [headers]
  (into {} (map (fn [[k v]]
                  [k {:present true
                      :value v
                      :type (cond
                              (re-matches #"^\d+$" v) :integer
                              (re-matches #"^true|false$" v) :boolean
                              :else :string)}])
                headers)))

(defn analyze-multiple-responses
  "Analyze multiple API responses to find patterns"
  [responses]
  (let [grouped (group-by (fn [r]
                             [(:method (:request-info r))
                              (:path (:request-info r))
                              (:status r)])
                          responses)]
    (into {} (map (fn [[[method path status] resps]]
                    [{:method method :path path :status status}
                     {:count (count resps)
                      :body-schema (merge-schemas (map :body-schema
                                                        (map #(analyze-response %) resps)))
                      :common-headers (find-common-headers (map :headers resps))
                      :variations (detect-variations resps)}])
                  grouped))))

(defn find-common-headers
  "Find headers that appear in all responses"
  [header-sets]
  (when (seq header-sets)
    (apply set/intersection (map (comp set keys) header-sets))))

(defn detect-variations
  "Detect variations in responses"
  [responses]
  (let [bodies (map :body responses)]
    {:unique-values (count (distinct bodies))
     :has-nulls (some nil? bodies)
     :value-types (set (map (fn [b] (cond
                                       (nil? b) :null
                                       (map? b) :object
                                       (sequential? b) :array
                                       (string? b) :string
                                       (number? b) :number
                                       (boolean? b) :boolean
                                       :else :unknown))
                             bodies))}))

(defn extract-patterns
  "Extract patterns from analyzed responses"
  [analyzed-responses]
  {:endpoints (keys analyzed-responses)
   :status-codes (set (map :status (keys analyzed-responses)))
   :common-response-structures (find-common-structures analyzed-responses)
   :data-patterns (extract-data-patterns analyzed-responses)})

(defn find-common-structures
  "Find common structures across different endpoints"
  [analyzed-responses]
  (let [schemas (map :body-schema (vals analyzed-responses))
        object-schemas (filter #(= (:type %) :object) schemas)]
    (when (seq object-schemas)
      {:common-fields (apply set/intersection
                             (map (comp set keys :properties) object-schemas))
       :field-types (reduce (fn [acc schema]
                              (merge-with merge-schema-pair
                                          acc
                                          (:properties schema)))
                            {}
                            object-schemas)})))

(defn extract-data-patterns
  "Extract data patterns from responses"
  [analyzed-responses]
  (reduce (fn [patterns [endpoint analysis]]
            (let [schema (:body-schema analysis)]
              (assoc patterns endpoint
                     {:type (:type schema)
                      :nullable (contains? (:value-types (:variations analysis)) :null)
                      :array-info (when (= (:type schema) :array)
                                    {:min-items (get-in schema [:min-items])
                                     :max-items (get-in schema [:max-items])
                                     :item-type (get-in schema [:items :type])})
                      :object-info (when (= (:type schema) :object)
                                     {:field-count (count (get schema :properties))
                                      :required-fields (find-required-fields analysis)})})))
          {}
          analyzed-responses))

(defn find-required-fields
  "Identify fields that appear to be required based on response analysis"
  [analysis]
  (when-let [props (get-in analysis [:body-schema :properties])]
    (set (keys (filter (fn [[_ schema]]
                         (not (contains? #{:null :mixed} (:type schema))))
                       props)))))

(defn generate-schema-from-responses
  "Generate an OpenAPI-compatible schema from analyzed responses"
  [analyzed-responses endpoint]
  (let [analysis (get analyzed-responses endpoint)
        schema (:body-schema analysis)]
    (schema->openapi schema)))

(defn schema->openapi
  "Convert internal schema representation to OpenAPI format"
  [schema]
  (case (:type schema)
    :integer {:type "integer"
              :minimum (:min schema)
              :maximum (:max schema)}
    :number {:type "number"
             :minimum (:min schema)
             :maximum (:max schema)}
    :string (cond-> {:type "string"}
              (:min-length schema) (assoc :minLength (:min-length schema))
              (:max-length schema) (assoc :maxLength (:max-length schema))
              (:format schema) (assoc :format (name (:format schema))))
    :boolean {:type "boolean"}
    :array {:type "array"
            :minItems (:min-items schema)
            :maxItems (:max-items schema)
            :items (when (:items schema)
                     (schema->openapi (:items schema)))}
    :object {:type "object"
             :properties (into {} (map (fn [[k v]]
                                          [k (schema->openapi v)])
                                        (:properties schema)))}
    :null {:type "null"}
    :mixed {:oneOf (map (fn [t] {:type (name t)}) (:possible-types schema))}
    {:type "string"}))

(defn analyze-error-responses
  "Analyze error responses to understand error patterns"
  [responses]
  (let [error-responses (filter #(>= (:status %) 400) responses)]
    {:error-count (count error-responses)
     :error-codes (frequencies (map :status error-responses))
     :error-patterns (detect-error-patterns error-responses)}))

(defn detect-error-patterns
  "Detect common error response patterns"
  [error-responses]
  (let [bodies (map :body error-responses)]
    {:has-error-field (some #(contains? % :error) bodies)
     :has-message-field (some #(contains? % :message) bodies)
     :has-code-field (some #(contains? % :code) bodies)
     :common-structure (when (every? map? bodies)
                         (apply set/intersection (map (comp set keys) bodies)))}))

(defn suggest-test-cases
  "Suggest test cases based on analyzed responses"
  [analyzed-responses]
  (mapcat (fn [[endpoint analysis]]
            (let [schema (:body-schema analysis)]
              [{:endpoint endpoint
                :test-type :schema-validation
                :description "Validate response matches observed schema"
                :expected-schema (schema->openapi schema)}
               {:endpoint endpoint
                :test-type :required-fields
                :description "Check all required fields are present"
                :required-fields (find-required-fields analysis)}
               (when (= (:type schema) :array)
                 {:endpoint endpoint
                  :test-type :array-bounds
                  :description "Test array size boundaries"
                  :min-items (get-in schema [:min-items])
                  :max-items (get-in schema [:max-items])})]))
          analyzed-responses))

(defn analyze-response-times
  "Analyze response time patterns"
  [responses]
  (let [times (map :duration responses)]
    (when (seq times)
      {:min (apply min times)
       :max (apply max times)
       :avg (/ (reduce + times) (count times))
       :median (nth (sort times) (/ (count times) 2))
       :p95 (nth (sort times) (int (* 0.95 (count times))))
       :p99 (nth (sort times) (int (* 0.99 (count times))))})))

(defn create-analysis-report
  "Create a comprehensive analysis report"
  [responses]
  (let [analyzed (analyze-multiple-responses responses)]
    {:summary {:total-responses (count responses)
               :unique-endpoints (count (set (map #(vector (:method (:request-info %))
                                                            (:path (:request-info %)))
                                                   responses)))
               :status-distribution (frequencies (map :status responses))}
     :patterns (extract-patterns analyzed)
     :schemas analyzed
     :error-analysis (analyze-error-responses responses)
     :performance (analyze-response-times responses)
     :suggested-tests (suggest-test-cases analyzed)}))
