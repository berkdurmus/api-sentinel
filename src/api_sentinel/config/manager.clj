(ns api-sentinel.config.manager
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [taoensso.timbre :as log]))

(def default-config
  {:api {:timeout 30000
         :follow-redirects? true
         :headers {}}
   
   :test {:parallel false
          :max-threads 10
          :retry-on-failure false
          :retry {:max-retries 3
                  :initial-delay 1000
                  :max-delay 30000
                  :multiplier 2}}
   
   :generation {:strategy :comprehensive
                :test-types [:valid :invalid :boundary]
                :num-cases-per-type 3
                :max-examples 100
                :seed nil}
   
   :reporting {:formats [:console]
               :verbose false
               :output-dir "./reports"
               :include-request-details true
               :include-response-body false}
   
   :validation {:strict false
                :warn-on-missing-examples true
                :check-response-schemas true}})

(defn load-config-file
  "Load configuration from file"
  [file-path]
  (try
    (when (.exists (io/file file-path))
      (-> file-path
          slurp
          edn/read-string))
    (catch Exception e
      (log/warn "Failed to load config file:" file-path "-" (.getMessage e))
      nil)))

(defn merge-configs
  "Deep merge configurations"
  [& configs]
  (apply merge-with
         (fn [v1 v2]
           (if (and (map? v1) (map? v2))
             (merge-configs v1 v2)
             v2))
         configs))

(defn load-env-config
  "Load configuration from environment variables"
  []
  (let [env-vars (System/getenv)
        prefix "API_SENTINEL_"]
    (reduce (fn [config [k v]]
              (when (str/starts-with? k prefix)
                (let [path (-> k
                               (subs (count prefix))
                               str/lower-case
                               (str/replace "_" "-")
                               (str/split #"\.")
                               (->> (map keyword)))]
                  (assoc-in config path
                            (try
                              (edn/read-string v)
                              (catch Exception _ v)))))
              config)
            {}
            env-vars)))

(defn validate-config
  "Validate configuration"
  [config]
  (let [errors (atom [])]
    
    ; Validate API configuration
    (when-not (pos? (get-in config [:api :timeout] 0))
      (swap! errors conj "API timeout must be positive"))
    
    ; Validate test configuration
    (when-not (pos? (get-in config [:test :max-threads] 0))
      (swap! errors conj "Max threads must be positive"))
    
    (when-not (pos? (get-in config [:test :retry :max-retries] 0))
      (swap! errors conj "Max retries must be positive"))
    
    ; Validate generation configuration
    (when-not (contains? #{:basic :comprehensive :exhaustive}
                         (get-in config [:generation :strategy]))
      (swap! errors conj "Invalid generation strategy"))
    
    ; Validate reporting configuration
    (let [formats (get-in config [:reporting :formats])]
      (when-not (every? #{:console :json :html} formats)
        (swap! errors conj "Invalid reporting format")))
    
    (if (empty? @errors)
      {:valid? true}
      {:valid? false
       :errors @errors})))

(defn load-config
  "Load configuration from multiple sources"
  [& {:keys [file env-vars cli-options]
      :or {env-vars true}}]
  (let [base-config default-config
        file-config (when file (load-config-file file))
        env-config (when env-vars (load-env-config))
        merged (merge-configs base-config
                              file-config
                              env-config
                              cli-options)
        validation (validate-config merged)]
    
    (when-not (:valid? validation)
      (log/error "Configuration validation failed:" (:errors validation))
      (throw (ex-info "Invalid configuration"
                      {:errors (:errors validation)})))
    
    merged))

(defn save-config
  "Save configuration to file"
  [config file-path]
  (spit file-path
        (with-out-str
          (clojure.pprint/pprint config))))

(defn get-config-value
  "Get configuration value by path"
  [config path]
  (get-in config path))

(defn set-config-value
  "Set configuration value by path"
  [config path value]
  (assoc-in config path value))

(defn config-middleware
  "Middleware to inject configuration"
  [handler config]
  (fn [request]
    (handler (assoc request :config config))))

(defn create-profile
  "Create a configuration profile"
  [name base-config overrides]
  {:name name
   :config (merge-configs base-config overrides)})

(defn load-profiles
  "Load configuration profiles from file"
  [file-path]
  (try
    (-> file-path
        slurp
        edn/read-string
        :profiles)
    (catch Exception e
      (log/warn "Failed to load profiles:" (.getMessage e))
      {})))

(defn select-profile
  "Select a configuration profile"
  [profiles profile-name]
  (get profiles profile-name))

(defn interpolate-config
  "Interpolate variables in configuration"
  [config variables]
  (clojure.walk/postwalk
   (fn [x]
     (if (and (string? x) (str/starts-with? x "${"))
       (let [var-name (-> x
                          (subs 2)
                          (str/split #"}")
                          first
                          keyword)]
         (get variables var-name x))
       x))
   config))
