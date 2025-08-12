(ns api-sentinel.openapi.parser
  (:require [clj-yaml.core :as yaml]
            [cheshire.core :as json]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [taoensso.timbre :as log])
  (:import [io.swagger.v3.parser OpenAPIV3Parser]
           [io.swagger.v3.oas.models OpenAPI]
           [io.swagger.v3.oas.models.media Schema]))

;; Forward declarations
(declare extract-parameters extract-request-body extract-responses)

(defn read-spec-file
  "Read OpenAPI spec from file (JSON or YAML)"
  [file-path]
  (let [content (slurp file-path)
        lower-path (str/lower-case file-path)]
    (cond
      (or (str/ends-with? lower-path ".yaml")
          (str/ends-with? lower-path ".yml"))
      (yaml/parse-string content)
      
      (str/ends-with? lower-path ".json")
      (json/parse-string content true)
      
      :else
      (throw (ex-info "Unsupported file format. Use .json, .yaml, or .yml"
                      {:file-path file-path})))))

(defn parse-openapi-spec
  "Parse OpenAPI specification using Swagger parser"
  [spec-path]
  (try
    (let [parser (OpenAPIV3Parser.)
          parse-result (.readLocation parser spec-path nil nil)]
      (if-let [messages (.getMessages parse-result)]
        (when (seq messages)
          (log/warn "OpenAPI parsing warnings:" messages)))
      
      (if-let [openapi (.getOpenAPI parse-result)]
        openapi
        (throw (ex-info "Failed to parse OpenAPI specification"
                        {:path spec-path
                         :messages (.getMessages parse-result)}))))
    (catch Exception e
      (log/error e "Error parsing OpenAPI spec")
      (throw e))))

(defn schema->clj
  "Convert Swagger Schema object to Clojure data structure"
  [^Schema schema]
  (when schema
    {:type (.getType schema)
     :format (.getFormat schema)
     :description (.getDescription schema)
     :example (.getExample schema)
     :default (.getDefault schema)
     :enum (when-let [enum-vals (.getEnum schema)]
             (vec enum-vals))
     :required? (boolean (.getRequired schema))
     :nullable? (boolean (.getNullable schema))
     :min (.getMinimum schema)
     :max (.getMaximum schema)
     :min-length (.getMinLength schema)
     :max-length (.getMaxLength schema)
     :pattern (.getPattern schema)
     :properties (when-let [props (.getProperties schema)]
                   (into {} (map (fn [[k v]] [k (schema->clj v)]) props)))
     :items (when-let [items (.getItems schema)]
              (schema->clj items))}))

(defn extract-operations
  "Extract all operations from OpenAPI spec"
  [^OpenAPI openapi]
  (let [paths (.getPaths openapi)
        servers (or (seq (.getServers openapi)) [])
        base-url (when (seq servers)
                   (.getUrl (first servers)))]
    (for [[path-str path-item] paths
          [method operation] (filter (fn [[_ op]] (some? op))
                                      [[:get (.getGet path-item)]
                                       [:post (.getPost path-item)]
                                       [:put (.getPut path-item)]
                                       [:delete (.getDelete path-item)]
                                       [:patch (.getPatch path-item)]
                                       [:head (.getHead path-item)]
                                       [:options (.getOptions path-item)]])]
      {:path path-str
       :method method
       :base-url base-url
       :operation-id (or (.getOperationId operation)
                         (str (name method) "-" (str/replace path-str #"[/{}]" "-")))
       :summary (.getSummary operation)
       :description (.getDescription operation)
       :tags (vec (.getTags operation))
       :parameters (extract-parameters operation)
       :request-body (extract-request-body operation)
       :responses (extract-responses operation)
       :security (vec (.getSecurity operation))})))

(defn extract-parameters
  "Extract parameters from an operation"
  [operation]
  (when-let [params (.getParameters operation)]
    (mapv (fn [param]
            {:name (.getName param)
             :in (.getIn param)
             :description (.getDescription param)
             :required? (.getRequired param)
             :schema (when-let [schema (.getSchema param)]
                       (schema->clj schema))
             :example (.getExample param)})
          params)))

(defn extract-request-body
  "Extract request body from an operation"
  [operation]
  (when-let [req-body (.getRequestBody operation)]
    {:description (.getDescription req-body)
     :required? (.getRequired req-body)
     :content (when-let [content (.getContent req-body)]
                (into {} (map (fn [[media-type media]]
                                [media-type
                                 {:schema (when-let [schema (.getSchema media)]
                                            (schema->clj schema))
                                  :example (.getExample media)
                                  :examples (when-let [examples (.getExamples media)]
                                              (into {} examples))}])
                              content)))}))

(defn extract-responses
  "Extract responses from an operation"
  [operation]
  (when-let [responses (.getResponses operation)]
    (into {} (map (fn [[status-code response]]
                    [status-code
                     {:description (.getDescription response)
                      :headers (when-let [headers (.getHeaders response)]
                                 (into {} headers))
                      :content (when-let [content (.getContent response)]
                                 (into {} (map (fn [[media-type media]]
                                                 [media-type
                                                  {:schema (when-let [schema (.getSchema media)]
                                                             (schema->clj schema))
                                                   :example (.getExample media)}])
                                               content)))}])
                  responses))))

(defn extract-components
  "Extract reusable components from OpenAPI spec"
  [^OpenAPI openapi]
  (when-let [components (.getComponents openapi)]
    {:schemas (when-let [schemas (.getSchemas components)]
                (into {} (map (fn [[name schema]]
                                [name (schema->clj schema)])
                              schemas)))
     :parameters (when-let [params (.getParameters components)]
                   (into {} params))
     :responses (when-let [responses (.getResponses components)]
                  (into {} responses))
     :request-bodies (when-let [bodies (.getRequestBodies components)]
                       (into {} bodies))
     :security-schemes (when-let [schemes (.getSecuritySchemes components)]
                         (into {} schemes))}))

(defn parse-spec
  "Main function to parse an OpenAPI specification"
  [spec-path]
  (log/info "Parsing OpenAPI specification from:" spec-path)
  (let [openapi (parse-openapi-spec spec-path)]
    {:info {:title (when-let [info (.getInfo openapi)]
                      (.getTitle info))
            :version (when-let [info (.getInfo openapi)]
                       (.getVersion info))
            :description (when-let [info (.getInfo openapi)]
                           (.getDescription info))}
     :servers (when-let [servers (.getServers openapi)]
                (mapv (fn [server]
                        {:url (.getUrl server)
                         :description (.getDescription server)})
                      servers))
     :operations (extract-operations openapi)
     :components (extract-components openapi)}))

(defn get-operation-by-id
  "Get a specific operation by its ID"
  [parsed-spec operation-id]
  (first (filter #(= (:operation-id %) operation-id)
                 (:operations parsed-spec))))

(defn get-operations-by-tag
  "Get all operations with a specific tag"
  [parsed-spec tag]
  (filter #(some #{tag} (:tags %))
          (:operations parsed-spec)))

(defn get-operations-by-path
  "Get all operations for a specific path"
  [parsed-spec path]
  (filter #(= (:path %) path)
          (:operations parsed-spec)))
