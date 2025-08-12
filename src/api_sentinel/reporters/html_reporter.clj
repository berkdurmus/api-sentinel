(ns api-sentinel.reporters.html-reporter
  (:require [hiccup.core :as h]
            [hiccup.page :as hp]
            [clojure.string :as str]))

(defn status-badge
  "Generate status badge HTML"
  [passed?]
  (if passed?
    [:span.badge.badge-success "PASS"]
    [:span.badge.badge-danger "FAIL"]))

(defn progress-bar
  "Generate progress bar HTML"
  [passed total]
  (let [percentage (if (zero? total) 0 (* 100 (/ passed total)))]
    [:div.progress
     [:div.progress-bar
      {:class (cond
                (>= percentage 90) "bg-success"
                (>= percentage 70) "bg-warning"
                :else "bg-danger")
       :style (str "width: " percentage "%")
       :role "progressbar"}
      (format "%.1f%%" percentage)]]))

(defn test-result-row
  "Generate table row for test result"
  [result]
  [:tr {:class (if (:passed? result) "table-success" "table-danger")}
   [:td (:test-id result)]
   [:td (:operation-id result)]
   [:td [:span.badge.badge-info (name (:test-type result))]]
   [:td [:code (str/upper-case (name (:method (:request result)))) " " (:path (:request result))]]
   [:td (:status (:response result))]
   [:td (str (:duration result) "ms")]
   [:td (status-badge (:passed? result))]])

(defn assertion-details
  "Generate assertion details HTML"
  [assertion]
  [:div.assertion
   [:h6 (str (name (:type assertion)) ": " (:message assertion))]
   (when (:expected assertion)
     [:p [:strong "Expected: "] [:code (str (:expected assertion))]])
   (when (:actual assertion)
     [:p [:strong "Actual: "] [:code (str (:actual assertion))]])])

(defn failed-test-card
  "Generate card for failed test"
  [result]
  [:div.card.mb-3
   [:div.card-header.bg-danger.text-white
    [:h5.mb-0 (:test-id result)]]
   [:div.card-body
    [:div.row
     [:div.col-md-6
      [:p [:strong "Operation: "] (:operation-id result)]
      [:p [:strong "Test Type: "] (name (:test-type result))]
      [:p [:strong "Request: "] 
       [:code (str/upper-case (name (:method (:request result)))) " " (:path (:request result))]]]
     [:div.col-md-6
      [:p [:strong "Response Status: "] (:status (:response result))]
      [:p [:strong "Duration: "] (str (:duration result) "ms")]]]
    [:hr]
    [:h6 "Failed Assertions:"]
    (for [assertion (filter (complement :passed?) (:assertions result))]
      (assertion-details assertion))]])

(defn generate-html-report
  "Generate HTML report from test results"
  [results file-path]
  (let [html (hp/html5
              [:head
               [:meta {:charset "utf-8"}]
               [:meta {:name "viewport" :content "width=device-width, initial-scale=1"}]
               [:title "API Sentinel Test Report"]
               [:link {:rel "stylesheet"
                       :href "https://cdn.jsdelivr.net/npm/bootstrap@5.1.3/dist/css/bootstrap.min.css"}]
               [:style
                "body { font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, 'Helvetica Neue', Arial, sans-serif; }
                 .badge { margin: 0 2px; }
                 .assertion { margin: 10px 0; padding: 10px; background: #f8f9fa; border-left: 3px solid #dc3545; }
                 .progress { height: 25px; }
                 .progress-bar { font-size: 14px; }"]]
              [:body
               [:div.container-fluid.py-4
                [:h1.text-center.mb-4 "API Sentinel Test Report"]
                
                ; Summary Card
                [:div.card.mb-4
                 [:div.card-header.bg-primary.text-white
                  [:h4.mb-0 "Test Summary"]]
                 [:div.card-body
                  [:div.row
                   [:div.col-md-3
                    [:h5 "Total Tests"]
                    [:p.display-6 (:total-tests results)]]
                   [:div.col-md-3
                    [:h5 "Passed"]
                    [:p.display-6.text-success (:passed-tests results)]]
                   [:div.col-md-3
                    [:h5 "Failed"]
                    [:p.display-6.text-danger (:failed-tests results)]]
                   [:div.col-md-3
                    [:h5 "Pass Rate"]
                    (progress-bar (:passed-tests results) (:total-tests results))]]]]
                
                ; Test Results Table
                [:div.card.mb-4
                 [:div.card-header
                  [:h4.mb-0 "Test Results"]]
                 [:div.card-body
                  [:div.table-responsive
                   [:table.table.table-hover
                    [:thead
                     [:tr
                      [:th "Test ID"]
                      [:th "Operation"]
                      [:th "Type"]
                      [:th "Request"]
                      [:th "Status"]
                      [:th "Duration"]
                      [:th "Result"]]]
                    [:tbody
                     (for [result (:test-results results)]
                       (test-result-row result))]]]]]
                
                ; Failed Tests Details
                (when-let [failed (seq (filter (complement :passed?) (:test-results results)))]
                  [:div.card
                   [:div.card-header.bg-danger.text-white
                    [:h4.mb-0 "Failed Test Details"]]
                   [:div.card-body
                    (for [result failed]
                      (failed-test-card result))]])
                
                ; Footer
                [:footer.text-center.text-muted.mt-5
                 [:p "Generated by API Sentinel at " 
                  (.toString (java.util.Date.))]]]])]
    (spit file-path html)
    (println "HTML report saved to:" file-path)))
