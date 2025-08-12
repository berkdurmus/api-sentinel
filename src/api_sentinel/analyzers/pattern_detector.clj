(ns api-sentinel.analyzers.pattern-detector
  (:require [clojure.string :as str]
            [clojure.set :as set]))

;; Forward declarations
(declare sequential-ids? detect-string-patterns detect-common-format
         common-prefixes common-suffixes detect-value-patterns
         detect-nested-patterns homogeneous-arrays? detect-nested-object-patterns
         count-decimal-places calculate-std-dev analyze-distribution
         field-correlation detect-enum-patterns detect-date-patterns)

(defn detect-id-patterns
  "Detect patterns in ID fields"
  [values]
  (let [numeric-ids (filter number? values)
        string-ids (filter string? values)
        uuid-ids (filter #(and (string? %)
                                (re-matches #"^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$" %))
                         values)]
    (cond
      (seq uuid-ids) {:type :uuid
                      :format "uuid"}
      (seq numeric-ids) {:type :numeric
                         :sequential? (sequential-ids? numeric-ids)
                         :min (apply min numeric-ids)
                         :max (apply max numeric-ids)}
      (seq string-ids) {:type :string
                        :patterns (detect-string-patterns string-ids)}
      :else {:type :unknown})))

(defn sequential-ids?
  "Check if IDs appear to be sequential"
  [ids]
  (let [sorted (sort ids)
        diffs (map - (rest sorted) sorted)]
    (and (seq diffs)
         (every? #(= 1 %) diffs))))

(defn detect-string-patterns
  "Detect patterns in string values"
  [strings]
  (let [lengths (map count strings)
        prefixes (common-prefixes strings)
        suffixes (common-suffixes strings)]
    {:min-length (apply min lengths)
     :max-length (apply max lengths)
     :common-prefix (first prefixes)
     :common-suffix (first suffixes)
     :format (detect-common-format strings)}))

(defn common-prefixes
  "Find common prefixes in strings"
  [strings]
  (when (seq strings)
    (let [min-len (apply min (map count strings))]
      (for [i (range min-len 0 -1)
            :let [prefix (subs (first strings) 0 i)]
            :when (every? #(str/starts-with? % prefix) strings)]
        prefix))))

(defn common-suffixes
  "Find common suffixes in strings"
  [strings]
  (when (seq strings)
    (let [min-len (apply min (map count strings))]
      (for [i (range min-len 0 -1)
            :let [suffix (subs (first strings) (- (count (first strings)) i))]
            :when (every? #(str/ends-with? % suffix) strings)]
        suffix))))

(defn detect-common-format
  "Detect common format patterns in strings"
  [strings]
  (cond
    (every? #(re-matches #"^\d+$" %) strings) :numeric-string
    (every? #(re-matches #"^[A-Z]+$" %) strings) :uppercase
    (every? #(re-matches #"^[a-z]+$" %) strings) :lowercase
    (every? #(re-matches #"^[A-Za-z0-9]+$" %) strings) :alphanumeric
    (every? #(re-matches #"^[A-Z][a-z]+$" %) strings) :capitalized
    (every? #(re-matches #"^[a-z]+_[a-z]+$" %) strings) :snake-case
    (every? #(re-matches #"^[a-z]+\-[a-z]+$" %) strings) :kebab-case
    (every? #(re-matches #"^[a-z]+[A-Z][a-z]+$" %) strings) :camel-case
    :else nil))

(defn detect-enum-patterns
  "Detect if values appear to be from an enumeration"
  [values]
  (let [unique-values (set values)
        total-count (count values)]
    (when (and (< (count unique-values) 20)  ; Reasonable enum size
               (> (/ total-count (count unique-values)) 1.5))  ; Values repeat
      {:is-enum true
       :values unique-values
       :frequency (frequencies values)})))

(defn detect-date-patterns
  "Detect date/time patterns in values"
  [values]
  (let [string-values (filter string? values)
        date-formats [{:pattern #"^\d{4}-\d{2}-\d{2}$"
                       :format :date}
                      {:pattern #"^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(.\d{3})?Z?$"
                       :format :date-time}
                      {:pattern #"^\d{2}/\d{2}/\d{4}$"
                       :format :us-date}
                      {:pattern #"^\d{13}$"
                       :format :timestamp-millis}]]
    (first (for [{:keys [pattern format]} date-formats
                 :when (and (seq string-values)
                            (every? #(re-matches pattern %) string-values))]
             {:type :date
              :format format}))))

(defn detect-numeric-patterns
  "Detect patterns in numeric values"
  [numbers]
  (when (seq numbers)
    {:range {:min (apply min numbers)
             :max (apply max numbers)}
     :all-positive? (every? pos? numbers)
     :all-integers? (every? integer? numbers)
     :decimal-places (when (some float? numbers)
                       (apply max (map count-decimal-places numbers)))
     :distribution (analyze-distribution numbers)}))

(defn count-decimal-places
  "Count decimal places in a number"
  [n]
  (if (integer? n)
    0
    (let [s (str n)
          parts (str/split s #"\.")]
      (if (= 2 (count parts))
        (count (second parts))
        0))))

(defn analyze-distribution
  "Analyze the distribution of numeric values"
  [numbers]
  (let [sorted (sort numbers)
        n (count numbers)]
    {:min (first sorted)
     :q1 (nth sorted (int (* 0.25 n)))
     :median (nth sorted (int (* 0.5 n)))
     :q3 (nth sorted (int (* 0.75 n)))
     :max (last sorted)
     :mean (/ (reduce + numbers) n)
     :std-dev (calculate-std-dev numbers)}))

(defn calculate-std-dev
  "Calculate standard deviation"
  [numbers]
  (let [mean (/ (reduce + numbers) (count numbers))
        squared-diffs (map #(Math/pow (- % mean) 2) numbers)
        variance (/ (reduce + squared-diffs) (count numbers))]
    (Math/sqrt variance)))

(defn detect-relationship-patterns
  "Detect relationships between fields"
  [records]
  (when (and (seq records) (every? map? records))
    (let [fields (keys (first records))]
      (for [field1 fields
            field2 fields
            :when (not= field1 field2)
            :let [correlation (field-correlation records field1 field2)]
            :when correlation]
        {:field1 field1
         :field2 field2
         :relationship correlation}))))

(defn field-correlation
  "Detect correlation between two fields"
  [records field1 field2]
  (let [values1 (map field1 records)
        values2 (map field2 records)]
    (cond
      ; Check if field2 is derived from field1
      (and (every? string? values1)
           (every? string? values2)
           (every? (fn [[v1 v2]] (str/includes? v2 v1))
                   (map vector values1 values2)))
      :derived
      
      ; Check if fields are always equal
      (every? (fn [[v1 v2]] (= v1 v2))
              (map vector values1 values2))
      :equal
      
      ; Check if one is a transformation of the other
      (and (every? string? values1)
           (every? string? values2)
           (every? (fn [[v1 v2]] (= (str/lower-case v1) v2))
                   (map vector values1 values2)))
      :lowercase-transform
      
      :else nil)))

(defn detect-nested-patterns
  "Detect patterns in nested structures"
  [values]
  (cond
    (every? map? values)
    {:type :object
     :common-keys (apply set/intersection (map (comp set keys) values))
     :optional-keys (apply set/union (map (comp set keys) values))
     :nested-patterns (detect-nested-object-patterns values)}
    
    (every? sequential? values)
    {:type :array
     :length-range {:min (apply min (map count values))
                    :max (apply max (map count values))}
     :homogeneous? (homogeneous-arrays? values)}
    
    :else nil))

(defn detect-nested-object-patterns
  "Detect patterns in nested objects"
  [objects]
  (let [all-keys (apply set/union (map (comp set keys) objects))]
    (into {} (for [k all-keys]
               [k (detect-value-patterns (map k objects))]))))

(defn homogeneous-arrays?
  "Check if arrays contain homogeneous elements"
  [arrays]
  (every? (fn [arr]
            (or (empty? arr)
                (apply = (map type arr))))
          arrays))

(defn detect-value-patterns
  "Detect patterns in a collection of values"
  [values]
  (let [non-nil-values (remove nil? values)]
    (cond
      (empty? non-nil-values)
      {:type :always-null}
      
      (every? number? non-nil-values)
      (detect-numeric-patterns non-nil-values)
      
      (every? string? non-nil-values)
      (or (detect-date-patterns non-nil-values)
          (detect-enum-patterns non-nil-values)
          (detect-string-patterns non-nil-values))
      
      (every? boolean? non-nil-values)
      {:type :boolean
       :true-ratio (/ (count (filter true? non-nil-values))
                      (count non-nil-values))}
      
      (every? map? non-nil-values)
      (detect-nested-patterns non-nil-values)
      
      (every? sequential? non-nil-values)
      (detect-nested-patterns non-nil-values)
      
      :else
      {:type :mixed
       :types (frequencies (map type values))})))

(defn detect-pagination-patterns
  "Detect pagination patterns in responses"
  [responses]
  (let [common-pagination-fields #{:page :offset :limit :total :has-next :has-previous
                                    :next-page :previous-page :total-pages :per-page}
        found-fields (filter common-pagination-fields
                             (apply set/union (map (comp set keys :body) responses)))]
    (when (seq found-fields)
      {:has-pagination true
       :pagination-fields found-fields
       :style (cond
                (contains? (set found-fields) :page) :page-based
                (contains? (set found-fields) :offset) :offset-based
                (contains? (set found-fields) :next-page) :cursor-based
                :else :unknown)})))

(defn suggest-validation-rules
  "Suggest validation rules based on detected patterns"
  [patterns]
  (cond
    (:is-enum patterns)
    {:type :enum
     :values (:values patterns)}
    
    (= :uuid (:format patterns))
    {:type :string
     :format :uuid}
    
    (= :date (:type patterns))
    {:type :string
     :format (:format patterns)}
    
    (:range patterns)
    {:type :number
     :minimum (get-in patterns [:range :min])
     :maximum (get-in patterns [:range :max])}
    
    (:min-length patterns)
    {:type :string
     :minLength (:min-length patterns)
     :maxLength (:max-length patterns)}
    
    :else nil))
